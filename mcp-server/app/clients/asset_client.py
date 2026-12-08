"""인증된 사용자 범위로 Asset REST API를 호출하는 클라이언트."""
from __future__ import annotations

from typing import Any

import httpx

from app.clients.http_client import (
    FixOpsHTTPClient,
    create_http_client,
    get_with_retry,
)
from app.core.config import get_settings


class AssetClientError(RuntimeError):
    """Asset 응답·연결 오류를 안전한 코드로 전달한다."""


class AssetClientAuthorizationError(AssetClientError):
    """Asset API에서 위임된 사용자 접근을 거부했다."""


class AssetRestClient:
    """사용자 JWT를 전달해 Asset 서비스에서 권한을 재검증한다."""

    def __init__(
        self,
        base_url: str | None = None,
        timeout_seconds: float | None = None,
        transport: httpx.AsyncBaseTransport | None = None,
    ):
        settings = get_settings()

        self.base_url = (
            base_url
            or settings.asset_service_url
        ).rstrip("/")
        self.timeout_seconds = timeout_seconds
        self.transport = transport

    async def list_assets(
        self,
        access_token: str,
        organization_id: int,
        complex_id: int | None = None,
    ) -> list[dict[str, Any]]:
        """조직·단지 범위 설비를 조회하고 응답 형태를 확인한다."""

        if (
            not isinstance(access_token, str)
            or not access_token.strip()
            or type(organization_id) is not int
            or organization_id <= 0
            or (
                complex_id is not None
                and (
                    type(complex_id) is not int
                    or complex_id <= 0
                )
            )
        ):
            raise AssetClientAuthorizationError("DELEGATED_CONTEXT_REQUIRED")

        params: dict[str, int] = {"organizationId": organization_id}
        if complex_id is not None:
            params["complexId"] = complex_id

        headers = {
            "Authorization": f"Bearer {access_token}",
        }

        try:
            async with create_http_client(
                self.base_url,
                timeout=self.timeout_seconds,
                transport=self.transport,
            ) as client:

                payload = await get_with_retry(
                    FixOpsHTTPClient(client),
                    "/api/assets",
                    params=params,
                    headers=headers,
                )

        except httpx.HTTPStatusError as exc:
            if exc.response.status_code in (401, 403):
                raise AssetClientAuthorizationError("ASSET_ACCESS_DENIED") from exc

            raise AssetClientError("ASSET_SERVICE_UNAVAILABLE") from exc

        except httpx.HTTPError as exc:
            raise AssetClientError("ASSET_SERVICE_UNAVAILABLE") from exc

        except ValueError as exc:
            raise AssetClientError("INVALID_ASSET_RESPONSE") from exc

        if not isinstance(payload, list):
            raise AssetClientError("INVALID_ASSET_RESPONSE")

        for item in payload:
            if not isinstance(item, dict):
                raise AssetClientError("INVALID_ASSET_RESPONSE")

            if (
                type(item.get("id")) is not int
                or item["id"] <= 0
                or type(item.get("organizationId")) is not int
                or item["organizationId"] != organization_id
                or "complexId" not in item
                or (
                    item["complexId"] is not None
                    and type(item["complexId"]) is not int
                )
                or item["complexId"] != complex_id
            ):
                raise AssetClientError("INVALID_ASSET_RESPONSE")

        return payload
