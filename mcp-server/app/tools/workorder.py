"""WorkOrder MCP Tool — 작업지시 목록 및 제목 검색."""

from datetime import datetime, timezone
from typing import Annotated, Any
from uuid import uuid4

from mcp.server.mcpserver import Context
from pydantic import Field

from app.clients.workorder_client import (
    WorkOrderClientError,
    WorkOrderRestClient,
    create_workorder_http_client,
)

from app.core.booking_context import (
    get_booking_context,
)

from app.schemas.tool_result import (
    build_tool_failure,
)

from app.schemas.workorder import (
    MAX_PAGE_SIZE,
)


TOOL_NAME = "search_work_orders"


def _failure(
    *,
    code: str,
    retryable: bool,
    trace_id: str,
) -> dict[str, Any]:

    result = build_tool_failure(
        tool_name=TOOL_NAME,
        code=code,
        retryable=retryable,
        trace_id=trace_id,
    )

    return result.model_dump(
        mode="json",
        by_alias=True,
    )


async def search_work_orders(
    query: Annotated[
        str,
        Field(
            max_length=200,
            description="검색할 작업지시 제목의 일부",
        ),
    ] = "",

    page: Annotated[
        int,
        Field(
            strict=True,
            ge=0,
            le=2**31 - 1,
            description="페이지 번호, 0부터 시작",
        ),
    ] = 0,

    size: Annotated[
        int,
        Field(
            strict=True,
            ge=1,
            le=MAX_PAGE_SIZE,
            description="페이지당 작업지시 개수 (1~20)",
        ),
    ] = 10,

    *,
    ctx: Context,

) -> dict[str, Any]:

    """작업지시 목록을 조회하거나 제목으로 검색한다.

    관리자에게는 권한이 있는 조직 및 단지의
    작업지시를 반환한다.

    기술자에게는 본인에게 배정된 작업지시만 반환한다.

    query를 생략하면 작업지시 목록을 반환한다.

    작업지시 ID를 모르는 상태에서 예약 가능 시간을
    조회하려면 이 도구를 먼저 사용한다.

    여러 작업지시가 검색되면 사용자에게 후보를 보여주고
    원하는 작업지시를 선택하도록 한다.

    일반 사용자는 본인 신고 조회 도구를 이용해야 한다.

    이 도구는 작업지시 또는 예약을 생성하거나 변경하지 않는다.
    """

    trace_id = str(uuid4())

    # 1. AI → MCP 위임 인증 검증
    delegated = get_booking_context(ctx)

    if delegated is None:

        return _failure(
            code="UNAUTHENTICATED",
            retryable=False,
            trace_id=trace_id,
        )

    # 2. WorkOrder REST API 호출
    try:

        async with create_workorder_http_client() as client:

            workorder_client = WorkOrderRestClient(
                client,
            )

            response = await workorder_client.search_work_orders(
                bearer=delegated.bearer,
                organization_id=delegated.organization_id,
                complex_id=delegated.complex_id,
                query=query,
                page=page,
                size=size,
            )

    except WorkOrderClientError as error:

        return _failure(
            code=error.code,
            retryable=error.retryable,
            trace_id=trace_id,
        )

    except (ValueError, TypeError):

        return _failure(
            code="DEPENDENCY_UNAVAILABLE",
            retryable=False,
            trace_id=trace_id,
        )

    # 3. 작업지시 응답 변환
    result_page = response.page

    items = [
        {
            "workOrderId": item.id,
            "title": item.title,
            "status": item.status,
            "estimatedDurationMinutes":
                item.estimatedDurationMinutes,
            "assignedTo": item.assignedTo,
        }
        for item in result_page.content
    ]

    # 4. 응답 시각
    checked_at = (
        response.checked_at
        or datetime.now(timezone.utc)
        .isoformat()
        .replace("+00:00", "Z")
    )

    # 5. 기존 MCP 응답 계약에 맞춰 반환
    return {
        "ok": True,
        "data": {
            "items": items,
            "page": result_page.number,
            "size": result_page.size,
            "count": len(items),
            "totalElements": result_page.totalElements,
            "totalPages": result_page.totalPages,
            "hasNext": (
                result_page.number + 1
                < result_page.totalPages
            ),
        },
        "meta": {
            "sourceService": "workorder",
            "resourceId": "workorder:list",
            "checkedAt": checked_at,
            "visibility": "ORG",
        },
    }


def register(mcp: Any) -> None:

    """WorkOrder MCP Tool 등록."""

    mcp.tool()(search_work_orders)