"""WorkOrder REST API 호출 클라이언트."""

from __future__ import annotations

from dataclasses import dataclass

import httpx

from pydantic import ValidationError

from app.clients.http_client import create_http_client
from app.core.config import get_settings
from app.schemas.workorder import (
    MAX_INT64,
    MAX_PAGE_SIZE,
    WorkOrderPage,
)


class WorkOrderClientError(RuntimeError):
    """WorkOrder API 호출 오류."""

    def __init__(
        self,
        code: str,
        retryable: bool = False,
    ) -> None:

        super().__init__(code)

        self.code = code
        self.retryable = retryable


@dataclass(frozen=True)
class WorkOrderSearchResult:

    page: WorkOrderPage

    checked_at: str | None = None


ERROR_MAP: dict[int, tuple[str, bool]] = {
    400: ("INVALID_INPUT", False),
    401: ("UNAUTHENTICATED", False),
    403: ("ORG_ACCESS_DENIED", False),
    404: ("RESOURCE_NOT_FOUND", False),
    429: ("RATE_LIMITED", True),
    500: ("DEPENDENCY_UNAVAILABLE", True),
    502: ("DEPENDENCY_UNAVAILABLE", True),
    503: ("DEPENDENCY_UNAVAILABLE", True),
    504: ("DEPENDENCY_UNAVAILABLE", True),
}


class WorkOrderRestClient:

    def __init__(
        self,
        client: httpx.AsyncClient,
    ) -> None:

        self.client = client

    async def search_work_orders(
        self,
        *,
        bearer: str,
        organization_id: int,
        complex_id: int | None = None,
        query: str = "",
        page: int = 0,
        size: int = 10,
    ) -> WorkOrderSearchResult:

        # 1. 위임 컨텍스트 검증
        if (
            not isinstance(bearer, str)
            or not bearer.startswith("Bearer ")
            or not bearer[7:].strip()
            or not bearer.isascii()
            or any(c.isspace() for c in bearer[7:])
        ):
            raise WorkOrderClientError(
                "UNAUTHENTICATED",
            )

        if (
            type(organization_id) is not int
            or not 1 <= organization_id <= MAX_INT64
        ):
            raise WorkOrderClientError(
                "INVALID_INPUT",
            )

        if complex_id is not None and (
            type(complex_id) is not int
            or not 1 <= complex_id <= MAX_INT64
        ):
            raise WorkOrderClientError(
                "INVALID_INPUT",
            )

        # 2. 검색 입력값 검증
        if (
            not isinstance(query, str)
            or len(query) > 200
            or type(page) is not int
            or not 0 <= page <= 2**31 - 1
            or type(size) is not int
            or not 1 <= size <= MAX_PAGE_SIZE
        ):
            raise WorkOrderClientError(
                "INVALID_INPUT",
            )

        # 3. Java REST 요청 파라미터
        params: dict[str, int | str] = {
            "organizationId": organization_id,
            "page": page,
            "size": size,
        }

        if complex_id is not None:
            params["complexId"] = complex_id

        # 제목 검색 파라미터 변환
        keyword = query.strip()

        if keyword:
            params["title"] = keyword

        headers = {
            "Authorization": bearer,
        }

        # 4. 관리자 또는 기술자 목록 조회
        try:
            response = await self.client.get(
                "/work-orders",
                params=params,
                headers=headers,
                follow_redirects=False,
            )

            # 관리자·기술자 분기
            # 관리자 권한이 없는 경우
            # 기술자 본인 작업지시 조회 API 확인
            if response.status_code == 403:

                response = await self.client.get(
                    "/work-orders/my",
                    params=params,
                    headers=headers,
                    follow_redirects=False,
                )

        except httpx.HTTPError as error:

            raise WorkOrderClientError(
                "DEPENDENCY_UNAVAILABLE",
                retryable=True,
            ) from error

        # 5. HTTP 상태 코드 검증
        if response.status_code != 200:

            code, retryable = ERROR_MAP.get(
                response.status_code,
                ("DEPENDENCY_UNAVAILABLE", False),
            )

            raise WorkOrderClientError(
                code,
                retryable,
            )

        # 6. Java 공통 응답 검증
        try:
            payload = response.json()

            if not isinstance(payload, dict):
                raise ValueError(
                    "Invalid WorkOrder response",
                )

            if payload.get("success") is not True:
                raise ValueError(
                    "Invalid WorkOrder result",
                )

            result_page = WorkOrderPage.model_validate(
                payload.get("data"),
            )

        except (ValueError, ValidationError) as error:

            raise WorkOrderClientError(
                "DEPENDENCY_UNAVAILABLE",
                retryable=False,
            ) from error

        # 7. 페이지 정보 검증
        if (
            result_page.number != page
            or result_page.size != size
            or len(result_page.content) > size
            or result_page.totalElements
            < len(result_page.content)
            or result_page.totalPages
            != (
                result_page.totalElements + size - 1
            ) // size
        ):
            raise WorkOrderClientError(
                "DEPENDENCY_UNAVAILABLE",
                retryable=False,
            )

        # 8. 조직 및 단지 응답 범위 검증
        # 실제 사용자 권한 검증은 Java에서 수행
        for item in result_page.content:

            if (
                item.organizationId != organization_id
                or item.complexId != complex_id
            ):
                raise WorkOrderClientError(
                    "DEPENDENCY_UNAVAILABLE",
                    retryable=False,
                )

        # 9. 응답 생성 시각
        checked_at = payload.get("timestamp")

        if not isinstance(checked_at, str):
            checked_at = None

        return WorkOrderSearchResult(
            page=result_page,
            checked_at=checked_at,
        )


def create_workorder_http_client(
    transport: httpx.AsyncBaseTransport | None = None,
) -> httpx.AsyncClient:

    settings = get_settings()

    return create_http_client(
        base_url=settings.workorder_service_url,
        transport=transport,
    )