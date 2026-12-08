
"""Booking MCP Tool — 방문 예약 가능 시간 조회 전용."""

from datetime import date as calendar_date
from typing import Annotated, Any
from uuid import uuid4

from mcp.server.mcpserver import Context
from pydantic import Field

from app.clients.schedule_grpc_client import (
    ScheduleGrpcClient,
    create_schedule_grpc_channel,
)

from app.core.booking_context import get_booking_context
from app.core.booking_result_adapter import to_booking_mcp_result
from app.core.config import get_settings

from app.schemas.tool_result import build_tool_failure

from app.services.schedule_grpc_executor import execute_grpc_tool

from fixops.schedule.v1 import schedule_pb2_grpc


TOOL_NAME = "get_available_slots"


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

    return to_booking_mcp_result(result)


async def get_available_slots(
    workOrderId: Annotated[
        int,
        Field(
            strict=True,
            ge=1,
            le=2**63 - 1,
            description="방문 예약 대상 작업지시 ID",
        ),
    ],
    date: Annotated[
        str,
        Field(
            min_length=10,
            max_length=10,
            pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$",
            description="예약 조회 날짜 (YYYY-MM-DD)",
        ),
    ],
    *,
    ctx: Context,
) -> dict[str, Any]:
    """작업지시의 방문 예약 가능 시간을 조회한다.

    작업지시 ID와 조회 날짜를 입력받는다.
    담당 기술자와 예상 작업 시간은 WorkOrder에서 확인한다.

    반환되는 시간은 UTC 기준이며 timeZone을 함께 제공한다.

    slots가 비어 있으면 예약 가능한 시간이 없는 것이다.
    이 도구는 실제 예약을 생성하거나 확정하지 않는다.
    """

    trace_id = str(uuid4())

    # 1. 위임 인증 검증
    delegated = get_booking_context(ctx)

    if delegated is None:
        return _failure(
            code="UNAUTHENTICATED",
            retryable=False,
            trace_id=trace_id,
        )

    # 2. 실제 달력 날짜 검증
    try:
        calendar_date.fromisoformat(date)

    except ValueError:
        return _failure(
            code="INVALID_INPUT",
            retryable=False,
            trace_id=trace_id,
        )

    # 3. gRPC 설정 조회
    settings = get_settings()

    try:
        # 4. gRPC 채널 생성 및 자동 종료 - 채널 생명주기를 관리
        async with create_schedule_grpc_channel() as channel:

            stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
                channel,
            )

            grpc_client = ScheduleGrpcClient(
                stub,
                service_key=settings.workorder_grpc_service_key,
                timeout=settings.workorder_grpc_timeout_seconds,
            )

            # 5. 기존 gRPC Executor 호출
            result = await execute_grpc_tool(
                grpc_client=grpc_client,
                work_order_id=workOrderId,
                target_date=date,
                bearer=delegated.bearer,
                organization_id=delegated.organization_id,
                complex_id=delegated.complex_id,
                trace_id=trace_id,
            )

    except ValueError:
        # 잘못된 서버 설정은 사용자 입력 오류와 구분
        return _failure(
            code="DEPENDENCY_UNAVAILABLE",
            retryable=False,
            trace_id=trace_id,
        )

    # 6. Booking 응답 계약 변환
    return to_booking_mcp_result(result)


def register(mcp: Any) -> None:
    """Booking Tool을 MCP Server에 등록한다."""

    mcp.tool()(get_available_slots)
