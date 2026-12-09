"""Read-only Asset MCP adapter with delegated scope."""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated, Any
import uuid

from mcp.server.mcpserver import Context
from pydantic import BaseModel, ConfigDict, Field
from app.core.config import get_settings
from app.core.delegation import DelegatedContext, parse_delegation
from app.clients.asset_client import (
    AssetClientAuthorizationError,
    AssetClientError,
    AssetRestClient,
)


MAX_SEARCH_LIMIT = 50
DEFAULT_SEARCH_LIMIT = 10


class GetAssetInfoArguments(BaseModel):
    """get_asset_info 입력 계약. 사용자·조직 권한 정보는 도구 인자로 받지 않는다."""

    model_config = ConfigDict(populate_by_name=True, strict=True, extra="forbid")

    asset_id: int = Field(alias="assetId", gt=0)


class SearchAssetsArguments(BaseModel):
    """search_assets 입력 계약. 검색어·단지 필터·최대 결과 수만 받는다."""

    model_config = ConfigDict(populate_by_name=True, strict=True, extra="forbid")

    query: str = Field(min_length=1, max_length=100)
    limit: int = Field(default=DEFAULT_SEARCH_LIMIT, ge=1, le=MAX_SEARCH_LIMIT)


class AssetToolError(RuntimeError):
    """토큰·내부 서버 주소 등 민감한 상류 오류를 감춘 안전한 도구 오류."""


class AssetToolAuthorizationError(AssetToolError):
    """위임된 사용자가 요청한 Asset 범위를 읽을 권한이 없을 때 발생한다."""


class AssetRestAdapter:
    """위임 사용자 토큰으로 권한이 확인되는 Asset REST 데이터를 읽는다."""

    def __init__(
        self,
        base_url: str | None = None,
        timeout_seconds: float = 5.0,
        client: AssetRestClient | None = None,
    ):
        self.client = client or AssetRestClient(base_url, timeout_seconds)

    async def get_asset_info(
        self, arguments: GetAssetInfoArguments, context: DelegatedContext
    ) -> dict[str, Any]:
        """인증된 사용자의 현재 범위에서 ID가 일치하는 설비 한 건을 반환한다."""
        # 현재 Asset REST에는 단건 조회 경로가 없어, 권한이 확인되는 목록에서 ID를 찾는다.
        assets = await self._list_assets(context, context.complex_id)
        asset = next((item for item in assets if item.get("id") == arguments.asset_id), None)
        if asset is None:
            # 없는 ID와 권한 밖 ID를 구분하지 않아 다른 조직 자원 존재 여부를 노출하지 않는다.
            raise AssetToolError("ASSET_NOT_FOUND")
        # MCP 결과에는 출처와 조회 시각을 함께 넣어 AI 답변의 근거를 표시한다.
        return {
            "sourceService": "asset",
            "resourceId": str(arguments.asset_id),
            "checkedAt": _utc_now(),
            "visibility": _visibility(context.complex_id),
            "data": _asset_fields(asset),
        }

    async def search_assets(
        self, arguments: SearchAssetsArguments, context: DelegatedContext
    ) -> dict[str, Any]:
        """위임 범위 안에서 검색하고 반환 레코드 수를 제한한다."""
        query = arguments.query.strip().casefold()
        if not query:
            raise AssetToolError("INVALID_SEARCH_QUERY")

        effective_complex_id = context.complex_id
        assets = await self._list_assets(context, effective_complex_id)
        matches = [
            item for item in assets
            if query in " ".join(
                str(item.get(field) or "")
                for field in ("assetCode", "name", "categoryName", "description")
            ).casefold()
        ][:arguments.limit]
        return {
            "sourceService": "asset",
            "resourceIds": [str(item["id"]) for item in matches if item.get("id") is not None],
            "checkedAt": _utc_now(),
            "visibility": _visibility(effective_complex_id),
            "assets": [_asset_fields(item) for item in matches],
        }

    async def _list_assets(
        self, context: DelegatedContext, complex_id: int | None = None
    ) -> list[dict[str, Any]]:
        try:
            # 사용자와 조직 범위는 MCP 도구 인자가 아닌 위임 컨텍스트만 사용한다.
            rows = await self.client.list_assets(
                context.access_token,
                context.organization_id,
                complex_id,
            )
            return _validate_rows(rows, context)
        except AssetClientAuthorizationError as error:
            raise AssetToolAuthorizationError(str(error)) from error
        except AssetClientError as error:
            raise AssetToolError(str(error)) from error


def _tool_error(tool_name: str, code: str, retryable: bool = False) -> dict[str, Any]:
    """안전한 오류 봉투. 토큰이나 상류 서비스 오류 본문은 반환하지 않는다."""
    return {
        "ok": False,
        "error": {"code": code, "retryable": retryable},
        "toolName": tool_name,
        "traceId": str(uuid.uuid4()),
    }


def register(
    mcp: Any,
) -> None:
    """Register read-only tools using the common MCP delegation contract."""
    adapter = AssetRestAdapter()

    @mcp.tool()
    async def get_asset_info(
        assetId: Annotated[int, Field(ge=1, description="조회할 설비 번호")],
        ctx: Context,
    ) -> dict[str, Any]:
        """현재 선택한 업무 조직·단지에서 설비 한 건의 정보를 조회한다."""
        context = parse_delegation(ctx.headers, get_settings().mcp_service_key)
        if context is None:
            return _tool_error("get_asset_info", "UNAUTHENTICATED")
        try:
            return _success(await adapter.get_asset_info(GetAssetInfoArguments(assetId=assetId), context))
        except AssetToolAuthorizationError:
            return _tool_error("get_asset_info", "ORG_ACCESS_DENIED")
        except AssetToolError as error:
            code = {"ASSET_NOT_FOUND":"RESOURCE_NOT_FOUND", "INVALID_SEARCH_QUERY":"INVALID_INPUT"}.get(str(error), "DEPENDENCY_UNAVAILABLE")
            return _tool_error(
                "get_asset_info",
                code,
                retryable=code == "DEPENDENCY_UNAVAILABLE",
            )

    @mcp.tool()
    async def search_assets(
        query: Annotated[str, Field(min_length=1, max_length=100, description="설비명, 코드, 카테고리 또는 설명 검색어")],
        limit: Annotated[int, Field(ge=1, le=MAX_SEARCH_LIMIT, description="최대 결과 수 (1~50)")] = DEFAULT_SEARCH_LIMIT,
        *,
        ctx: Context,
    ) -> dict[str, Any]:
        """허용된 업무 조직·단지 안에서 설비명, 코드, 카테고리, 설명을 검색한다."""
        context = parse_delegation(ctx.headers, get_settings().mcp_service_key)
        if context is None:
            return _tool_error("search_assets", "UNAUTHENTICATED")
        try:
            arguments = SearchAssetsArguments(query=query, limit=limit)
            return _success(await adapter.search_assets(arguments, context))
        except AssetToolAuthorizationError:
            return _tool_error("search_assets", "ORG_ACCESS_DENIED")
        except AssetToolError as error:
            code = {"ASSET_NOT_FOUND":"RESOURCE_NOT_FOUND", "INVALID_SEARCH_QUERY":"INVALID_INPUT"}.get(str(error), "DEPENDENCY_UNAVAILABLE")
            return _tool_error(
                "search_assets",
                code,
                retryable=code == "DEPENDENCY_UNAVAILABLE",
            )


def _asset_fields(asset: dict[str, Any]) -> dict[str, Any]:
    """현재 Asset REST가 반환하는 필드 중 허용한 항목만 MCP 결과에 담는다."""
    allowed_fields = (
        "id", "organizationId", "complexId", "locationId", "categoryId",
        "categoryName", "assetCode", "name", "description", "status",
        "createdAt", "updatedAt",
    )
    result = {field: asset.get(field) for field in allowed_fields if field in asset}
    # 설명은 자연어 AI 응답에 들어갈 수 있으므로 길이를 제한한다.
    description = result.get("description")
    if isinstance(description, str) and len(description) > 200:
        result["description"] = description[:200]
        result["descriptionTruncated"] = True
    for field, value in result.items():
        if isinstance(value, str) and len(value) > 200:
            result[field] = value[:200]
            result["truncated"] = True
    return result


def _visibility(complex_id: int | None) -> str:
    """조회 결과의 범위 메타데이터를 만든다."""
    return "complex" if complex_id is not None else "organization"


def _utc_now() -> str:
    """도구 결과에 넣을 현재 UTC 시각을 ISO 8601 형식으로 반환한다."""
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _validate_rows(rows, context):
    """Reject the entire response on scope mismatch, duplicates or invalid DTO."""
    def positive(value):
        return type(value) is int and 0 < value <= 2**63 - 1
    if not isinstance(rows, list):
        raise AssetToolError("INVALID_ASSET_RESPONSE")
    seen = set()
    for row in rows:
        if not isinstance(row, dict):
            raise AssetToolError("INVALID_ASSET_RESPONSE")
        if (not positive(row.get("id")) or row["id"] in seen
                or not positive(row.get("organizationId"))
                or row["organizationId"] != context.organization_id
                or "complexId" not in row
                or (row["complexId"] is not None and not positive(row["complexId"]))
                or row["complexId"] != context.complex_id
                or not positive(row.get("locationId"))
                or not positive(row.get("categoryId"))
                or row.get("status") not in ("ACTIVE", "INACTIVE")
                or any(not isinstance(row.get(k), str) for k in ("name", "assetCode", "categoryName"))
                or (row.get("description") is not None and not isinstance(row["description"], str))):
            raise AssetToolError("INVALID_ASSET_RESPONSE")
        for field in ("createdAt", "updatedAt"):
            value = row.get(field)
            try:
                if not isinstance(value, str) or len(value)>40 or datetime.fromisoformat(value.replace("Z","+00:00")).tzinfo is None:
                    raise ValueError()
            except ValueError:
                raise AssetToolError("INVALID_ASSET_RESPONSE") from None
        seen.add(row["id"])
    return rows


def _success(result):
    meta = {key: result[key] for key in ("sourceService", "checkedAt", "visibility")}
    if "resourceId" in result:
        meta["resourceId"] = result["resourceId"]
        data = result["data"]
    else:
        meta["resourceIds"] = result["resourceIds"]
        data = {"assets": result["assets"]}
    return {"ok": True, "data": data, "meta": meta}
