"""인증된 사용자 범위로 Asset REST API를 호출하는 클라이언트."""
from __future__ import annotations

import os
from typing import Any

import httpx


class AssetClientError(RuntimeError):
    """Asset 응답·연결 오류를 안전한 코드로 전달한다."""


class AssetClientAuthorizationError(AssetClientError):
    """Asset API에서 위임된 사용자 접근을 거부했다."""


class AssetRestClient:
    """사용자 JWT를 전달해 Asset 서비스에서 권한을 재검증한다."""

    def __init__(
        self,
        base_url: str | None = None,
        timeout_seconds: float = 5.0,
        transport: httpx.AsyncBaseTransport | None = None,
    ):
        self.base_url = (base_url or os.getenv("ASSET_SERVICE_URL", "http://asset:8082")).rstrip("/")
        self.timeout_seconds = timeout_seconds
        self.transport = transport

    async def list_assets(
        self,
        access_token: str,
        organization_id: int,
        complex_id: int | None = None,
    ) -> list[dict[str, Any]]:
        """조직·단지 범위 설비를 조회하고 응답 형태를 확인한다."""
        if not access_token or organization_id <= 0:
            raise AssetClientAuthorizationError("DELEGATED_CONTEXT_REQUIRED")

        params: dict[str, int] = {"organizationId": organization_id}
        if complex_id is not None:
            params["complexId"] = complex_id

        try:
            async with httpx.AsyncClient(
                timeout=self.timeout_seconds,
                transport=self.transport,
                follow_redirects=False,
            ) as client:
                response = await client.get(
                    f"{self.base_url}/api/assets",
                    params=params,
                    headers={"Authorization": f"Bearer {access_token}"},
                )
            if response.status_code in (401, 403):
                raise AssetClientAuthorizationError("ASSET_ACCESS_DENIED")
            if response.status_code != 200:
                raise AssetClientError("ASSET_SERVICE_UNAVAILABLE")
            payload = response.json()
        except AssetClientAuthorizationError:
            raise
        except (httpx.HTTPError, ValueError) as error:
            raise AssetClientError("ASSET_SERVICE_UNAVAILABLE") from error

        if not isinstance(payload, list) or any(not isinstance(item, dict) for item in payload):
            raise AssetClientError("INVALID_ASSET_RESPONSE")
        return payload
