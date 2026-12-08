"""Asset REST 조회를 MCP 도구와 연결하기 위한 어댑터.

아직 MCP 서버에 공개 도구로 등록하지 않았다. 서버가 인증된 사용자 위임 컨텍스트를
도구 인자와 별도로 전달하도록 연결한 뒤 등록해야 한다.
"""
from __future__ import annotations

import uuid
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Annotated, Any, Callable

import httpx
from mcp.server.mcpserver import Context
from opentelemetry.trace import SpanKind, Status, StatusCode
from pydantic import BaseModel, ConfigDict, Field

from app.clients.asset_client import (
    AssetClientAuthorizationError,
    AssetClientError,
    AssetRestClient,
)
from app.core.delegated_context import delegated_headers
from app.core.mcp_result_adapter import adapt_tool_result
from app.core.telemetry import operation_span
from app.core.tool_error_mapper import map_http_error
from app.schemas.tool_result import (
    build_tool_success,
    build_tool_failure,
)


MAX_SEARCH_LIMIT = 50
MAX_TEXT = 200
DEFAULT_SEARCH_LIMIT = 10


class GetAssetInfoArguments(BaseModel):
    """get_asset_info 입력 계약. 사용자·조직 권한 정보는 도구 인자로 받지 않는다."""

    model_config = ConfigDict(populate_by_name=True)

    asset_id: int = Field(alias="assetId", gt=0)


class SearchAssetsArguments(BaseModel):
    """search_assets 입력 계약. 검색어·단지 필터·최대 결과 수만 받는다."""

    model_config = ConfigDict(populate_by_name=True)

    query: str = Field(min_length=1, max_length=100)
    complex_id: int | None = Field(default=None, alias="complexId", gt=0)
    limit: int = Field(default=DEFAULT_SEARCH_LIMIT, ge=1, le=MAX_SEARCH_LIMIT)


@dataclass(frozen=True)
class DelegatedAssetContext:
    """MCP 호스트가 인증 후 전달하는 신뢰된 사용자 범위 정보.

    이 값은 AI가 만든 Tool 인자에서 가져오면 안 된다.
    """

    access_token: str
    organization_id: int
    complex_id: int | None = None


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
        self, arguments: GetAssetInfoArguments, context: DelegatedAssetContext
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
        self, arguments: SearchAssetsArguments, context: DelegatedAssetContext
    ) -> dict[str, Any]:
        """위임 범위 안에서 검색하고 반환 레코드 수를 제한한다."""
        query = arguments.query.strip().casefold()
        if not query:
            raise AssetToolError("INVALID_SEARCH_QUERY")

        # complexId는 조회 범위를 좁히는 필터다. 실제 접근 가능 여부는 Asset REST가
        # 전달된 사용자 JWT를 사용해 Member 권한 확인을 거쳐 검증한다.
        effective_complex_id = (
            arguments.complex_id if arguments.complex_id is not None else context.complex_id
        )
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
        self, context: DelegatedAssetContext, complex_id: int | None = None
    ) -> list[dict[str, Any]]:
        try:
            # 사용자와 조직 범위는 MCP 도구 인자가 아닌 위임 컨텍스트만 사용한다.
            return await self.client.list_assets(
                context.access_token,
                context.organization_id,
                complex_id,
            )
        except AssetClientAuthorizationError as error:
            raise AssetToolAuthorizationError(str(error)) from error
        except AssetClientError as error:
            raise AssetToolError(str(error)) from error


def _tool_error(tool_name: str, code: str, retryable: bool = False) -> dict[str, Any]:
    """안전한 오류 봉투. 토큰이나 상류 서비스 오류 본문은 반환하지 않는다."""

    return build_tool_failure(
        tool_name=tool_name,
        code=code,
        retryable=retryable,
        trace_id=str(uuid.uuid4()),
    ).model_dump(by_alias=True)


def register(
    mcp: Any,
    delegated_context: Callable[[Context], DelegatedAssetContext | None],
) -> None:
    """Asset 읽기 전용 MCP 도구 두 개를 서버에 등록한다.

    인증 헤더 해석은 공용 MCP 인증 담당자가 제공하는 위임 컨텍스트 함수에
    맡긴다. Asset 도구가 자체적으로 사용자·조직 신뢰 여부를 판단하지 않는다.
    """
    adapter = AssetRestAdapter()

    @mcp.tool()
    async def get_asset_info(
        assetId: Annotated[int, Field(ge=1, description="조회할 설비 번호")],
        ctx: Context,
    ) -> dict[str, Any]:
        """현재 선택한 업무 조직·단지에서 설비 한 건의 정보를 조회한다."""
        context = delegated_context(ctx)
        if context is None:
            return _tool_error("get_asset_info", "UNAUTHENTICATED")
        try:
            return await adapter.get_asset_info(GetAssetInfoArguments(assetId=assetId), context)
        except AssetToolAuthorizationError:
            return _tool_error("get_asset_info", "ORG_ACCESS_DENIED")
        except AssetToolError as error:
            code = str(error)
            return _tool_error(
                "get_asset_info",
                code,
                retryable=code == "ASSET_SERVICE_UNAVAILABLE",
            )

    @mcp.tool()
    async def search_assets(
        query: Annotated[str, Field(min_length=1, max_length=100, description="설비명, 코드, 카테고리 또는 설명 검색어")],
        complexId: Annotated[int | None, Field(ge=1, description="검색할 단지 번호. 생략하면 현재 선택 단지 사용")] = None,
        limit: Annotated[int, Field(ge=1, le=MAX_SEARCH_LIMIT, description="최대 결과 수 (1~50)")] = DEFAULT_SEARCH_LIMIT,
        *,
        ctx: Context,
    ) -> dict[str, Any]:
        """허용된 업무 조직·단지 안에서 설비명, 코드, 카테고리, 설명을 검색한다."""
        context = delegated_context(ctx)
        if context is None:
            return _tool_error("search_assets", "UNAUTHENTICATED")
        try:
            arguments = SearchAssetsArguments(query=query, complexId=complexId, limit=limit)
            return await adapter.search_assets(arguments, context)
        except AssetToolAuthorizationError:
            return _tool_error("search_assets", "ORG_ACCESS_DENIED")
        except AssetToolError as error:
            code = str(error)
            return _tool_error(
                "search_assets",
                code,
                retryable=code == "ASSET_SERVICE_UNAVAILABLE",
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
    return result


def _visibility(complex_id: int | None) -> str:
    """조회 결과의 범위 메타데이터를 만든다."""
    return "complex" if complex_id is not None else "organization"


def _utc_now() -> str:
    """도구 결과에 넣을 현재 UTC 시각을 ISO 8601 형식으로 반환한다."""
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
