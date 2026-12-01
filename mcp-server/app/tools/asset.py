"""Asset REST 조회를 MCP 도구와 연결하기 위한 어댑터.

아직 MCP 서버에 공개 도구로 등록하지 않았다. 서버가 인증된 사용자 위임 컨텍스트를
도구 인자와 별도로 전달하도록 연결한 뒤 등록해야 한다.
"""
from __future__ import annotations

import os
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

import httpx
from pydantic import BaseModel, ConfigDict, Field


MAX_SEARCH_LIMIT = 50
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

    def __init__(self, base_url: str | None = None, timeout_seconds: float = 5.0):
        # Compose에서는 asset 서비스 이름으로 접근하고, 필요하면 환경 변수로 주소를 바꾼다.
        self.base_url = (base_url or os.getenv("ASSET_SERVICE_URL", "http://asset:8082")).rstrip("/")
        self.timeout_seconds = timeout_seconds

    async def get_asset_info(
        self, arguments: GetAssetInfoArguments, context: DelegatedAssetContext
    ) -> dict[str, Any]:
        """인증된 사용자의 현재 범위에서 ID가 일치하는 설비 한 건을 반환한다."""
        # 현재 Asset REST에는 단건 조회 경로가 없어, 권한이 확인되는 목록에서 ID를 찾는다.
        assets = await self._list_assets(context)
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
        # 조직 ID와 JWT가 위임 컨텍스트에 없으면 요청을 보내지 않는다.
        if not context.access_token or context.organization_id <= 0:
            raise AssetToolAuthorizationError("DELEGATED_CONTEXT_REQUIRED")

        # 조직 ID는 AI가 입력한 값이 아니라 MCP 호스트가 전달한 값만 쓴다.
        params: dict[str, int] = {"organizationId": context.organization_id}
        if complex_id is not None:
            params["complexId"] = complex_id

        try:
            async with httpx.AsyncClient(timeout=self.timeout_seconds) as client:
                response = await client.get(
                    f"{self.base_url}/api/assets",
                    params=params,
                    # 사용자 JWT를 전달해 Asset과 Member가 실제 권한을 재검증하게 한다.
                    headers={"Authorization": f"Bearer {context.access_token}"},
                )
            if response.status_code in (401, 403):
                # 인증·인가 실패는 대체 조회로 우회하지 않는다.
                raise AssetToolAuthorizationError("ASSET_ACCESS_DENIED")
            response.raise_for_status()
            payload = response.json()
        except AssetToolAuthorizationError:
            raise
        except (httpx.HTTPError, ValueError) as error:
            raise AssetToolError("ASSET_SERVICE_UNAVAILABLE") from error

        if not isinstance(payload, list) or any(not isinstance(item, dict) for item in payload):
            raise AssetToolError("INVALID_ASSET_RESPONSE")
        return payload


def _asset_fields(asset: dict[str, Any]) -> dict[str, Any]:
    """현재 Asset REST가 반환하는 필드 중 허용한 항목만 MCP 결과에 담는다."""
    allowed_fields = (
        "id", "organizationId", "complexId", "locationId", "categoryId",
        "categoryName", "assetCode", "name", "description", "status",
        "createdAt", "updatedAt",
    )
    return {field: asset.get(field) for field in allowed_fields if field in asset}


def _visibility(complex_id: int | None) -> str:
    """조회 결과의 범위 메타데이터를 만든다."""
    return "complex" if complex_id is not None else "organization"


def _utc_now() -> str:
    """도구 결과에 넣을 현재 UTC 시각을 ISO 8601 형식으로 반환한다."""
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
