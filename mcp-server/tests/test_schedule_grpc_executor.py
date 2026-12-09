from unittest.mock import AsyncMock

import grpc
import pytest

from app.services.schedule_grpc_executor import execute_grpc_tool
from fixops.schedule.v1 import schedule_pb2
<<<<<<< HEAD
from app.clients.schedule_grpc_client import ScheduleGrpcClient
=======
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48

>>>>>>> feature/bigchange


# 공통 테스트 요청 데이터
REQUEST_ARGS = {
    "work_order_id": 3,
    "target_date": "2026-12-09",
    "bearer": "Bearer test-token",
    "organization_id": 1,
    "complex_id": 3,
}


# 1. 예약 가능 시간 정상 조회
@pytest.mark.asyncio
async def test_execute_grpc_tool_success():
    response = schedule_pb2.AvailabilityResponse(
        work_order_id=3,
        date="2026-12-09",
        time_zone="Asia/Seoul",
        duration_minutes=60,
        slot_interval_minutes=30,
        slots=[
            schedule_pb2.AvailableSlot(
                slot_id="slot-001",
                start_at="2026-12-09T00:00:00Z",
                end_at="2026-12-09T01:00:00Z",
            ),
        ],
<<<<<<< HEAD
        checked_at="2026-12-08T08:00:00Z",
    )

    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
=======
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
>>>>>>> feature/bigchange
    )

    mock_client.get_available_slots.return_value = response

    result = await execute_grpc_tool(
        grpc_client=mock_client,
<<<<<<< HEAD
        **REQUEST_ARGS,
=======
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
>>>>>>> feature/bigchange
        trace_id="test-trace-001",
    )

    assert result.ok is True
    assert result.tool_name == "get_available_slots"
    assert result.trace_id == "test-trace-001"

    assert result.data["workOrderId"] == 3
    assert result.data["date"] == "2026-12-09"
    assert result.data["timeZone"] == "Asia/Seoul"
    assert result.data["durationMinutes"] == 60
    assert result.data["slotIntervalMinutes"] == 30

    assert len(result.data["slots"]) == 1

    slot = result.data["slots"][0]

    assert slot["slotId"] == "slot-001"
    assert slot["startAt"] == "2026-12-09T00:00:00Z"
    assert slot["endAt"] == "2026-12-09T01:00:00Z"

    mock_client.get_available_slots.assert_awaited_once_with(
<<<<<<< HEAD
        **REQUEST_ARGS,
=======
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
>>>>>>> feature/bigchange
    )


# 2. 예약 가능 시간 없음
@pytest.mark.asyncio
async def test_execute_grpc_tool_empty_slots():
    response = schedule_pb2.AvailabilityResponse(
        work_order_id=3,
        date="2026-12-09",
        time_zone="Asia/Seoul",
        duration_minutes=60,
        slot_interval_minutes=30,
        slots=[],
<<<<<<< HEAD
        checked_at="2026-12-08T08:00:00Z",
    )

    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
=======
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
>>>>>>> feature/bigchange
    )

    mock_client.get_available_slots.return_value = response

    result = await execute_grpc_tool(
        grpc_client=mock_client,
<<<<<<< HEAD
        **REQUEST_ARGS,
=======
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
>>>>>>> feature/bigchange
        trace_id="test-trace-002",
    )

    assert result.ok is True
    assert result.data["workOrderId"] == 3
    assert result.data["slots"] == []
    assert result.trace_id == "test-trace-002"

    mock_client.get_available_slots.assert_awaited_once_with(
        **REQUEST_ARGS,
    )


# 3. gRPC 상태 코드별 에러 변환
@pytest.mark.parametrize(
    "status_code, expected_code, retryable",
    [
        (
            grpc.StatusCode.UNAUTHENTICATED,
            "UNAUTHENTICATED",
            False,
        ),
        (
            grpc.StatusCode.PERMISSION_DENIED,
            "ORG_ACCESS_DENIED",
            False,
        ),
        (
            grpc.StatusCode.NOT_FOUND,
            "RESOURCE_NOT_FOUND",
            False,
        ),
        (
            grpc.StatusCode.UNAVAILABLE,
            "DEPENDENCY_UNAVAILABLE",
            True,
        ),
        (
            grpc.StatusCode.DEADLINE_EXCEEDED,
            "DEPENDENCY_UNAVAILABLE",
            True,
        ),
    ],
)
@pytest.mark.asyncio
async def test_execute_grpc_tool_error(
    status_code,
    expected_code,
    retryable,
):
    error = grpc.aio.AioRpcError(
        code=status_code,
        initial_metadata=None,
        trailing_metadata=None,
        details="Test gRPC error",
    )

    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
    )

    mock_client.get_available_slots.side_effect = error

    result = await execute_grpc_tool(
        grpc_client=mock_client,
<<<<<<< HEAD
        **REQUEST_ARGS,
=======
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
>>>>>>> feature/bigchange
        trace_id="test-trace-003",
    )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is retryable

    assert result.tool_name == "get_available_slots"
    assert result.trace_id == "test-trace-003"


# 4. 지원하지 않는 gRPC 상태 코드
@pytest.mark.asyncio
async def test_execute_grpc_tool_unsupported_error():
    error = grpc.aio.AioRpcError(
        code=grpc.StatusCode.DATA_LOSS,
        initial_metadata=None,
        trailing_metadata=None,
        details="Unsupported status",
    )

    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
    )

    mock_client.get_available_slots.side_effect = error

<<<<<<< HEAD
    result = await execute_grpc_tool(
        grpc_client=mock_client,
        **REQUEST_ARGS,
        trace_id="test-trace-004",
    )

    assert result.ok is False
    assert result.error.code == "INTERNAL_ERROR"
    assert result.error.retryable is False
    assert result.trace_id == "test-trace-004"
=======
    with pytest.raises(
        ValueError,
        match="Unsupported gRPC status",
    ):
        await execute_grpc_tool(
            grpc_client=mock_client,
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
            trace_id="test-trace-004",
        )
>>>>>>> feature/bigchange


# 5. 잘못된 입력값 처리
@pytest.mark.asyncio
async def test_execute_grpc_tool_invalid_input():
    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
    )

    mock_client.get_available_slots.side_effect = ValueError(
        "Invalid date format"
    )

<<<<<<< HEAD
    invalid_args = {
        **REQUEST_ARGS,
        "target_date": "invalid-date",
    }

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        **invalid_args,
        trace_id="test-trace-005",
    )

    assert result.ok is False
    assert result.error.code == "INVALID_INPUT"
    assert result.error.retryable is False
    assert result.trace_id == "test-trace-005"


@pytest.mark.asyncio
async def test_execute_grpc_tool_failed_precondition():
    error = grpc.aio.AioRpcError(
        code=grpc.StatusCode.FAILED_PRECONDITION,
        initial_metadata=None,
        trailing_metadata=None,
        details="Invalid work order state",
    )

    mock_client = AsyncMock(
        spec=ScheduleGrpcClient,
    )

    mock_client.get_available_slots.side_effect = error

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        **REQUEST_ARGS,
        trace_id="test-trace-006",
    )

    assert result.ok is False
    assert result.error.code == "INVALID_STATE_TRANSITION"
    assert result.error.retryable is False
=======
    with pytest.raises(ValueError, match="Invalid date format"):
        await execute_grpc_tool(
            grpc_client=mock_client,
            work_order_id=100,
            target_date="invalid-date",
            context=CONTEXT,
            service_key=KEY,
            trace_id="test-trace-005",
        )
>>>>>>> feature/bigchange
