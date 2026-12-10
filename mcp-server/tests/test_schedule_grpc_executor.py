from unittest.mock import AsyncMock

import grpc
import pytest

from app.services.schedule_grpc_executor import execute_grpc_tool
from fixops.schedule.v1 import schedule_pb2
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48



@pytest.mark.asyncio
async def test_execute_grpc_tool_success():
    response = schedule_pb2.AvailabilityResponse(
        slots=[
            schedule_pb2.AvailableSlot(
                slot_id="slot-001",
                start_at="2026-12-01T09:00:00Z",
                end_at="2026-12-01T10:00:00Z",
            ),
        ],
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
    )

    mock_client = AsyncMock()
    mock_client.get_available_slots.return_value = response

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
        trace_id="test-trace-001",
    )

    assert result.ok is True
    assert result.tool_name == "get_available_slots"
    assert result.trace_id == "test-trace-001"
    assert result.data["slots"][0]["slotId"] == "slot-001"
    assert result.data["slots"][0]["startAt"] == (
        "2026-12-01T09:00:00Z"
    )
    assert result.data["checkedAt"] == (
        "2026-11-22T08:00:00Z"
    )

    mock_client.get_available_slots.assert_awaited_once_with(
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
    )


@pytest.mark.asyncio
async def test_execute_grpc_tool_empty_slots():
    response = schedule_pb2.AvailabilityResponse(
        slots=[],
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
    )

    mock_client = AsyncMock()
    mock_client.get_available_slots.return_value = response

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
        trace_id="test-trace-002",
    )

    assert result.ok is True
    assert result.data["slots"] == []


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

    mock_client = AsyncMock()
    mock_client.get_available_slots.side_effect = error

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
        trace_id="test-trace-003",
    )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is retryable
    assert result.tool_name == "get_available_slots"
    assert result.trace_id == "test-trace-003"


@pytest.mark.asyncio
async def test_execute_grpc_tool_failed_precondition():
    error = grpc.aio.AioRpcError(
        code=grpc.StatusCode.FAILED_PRECONDITION,
        initial_metadata=None,
        trailing_metadata=None,
        details="Invalid state transition",
    )

    mock_client = AsyncMock()
    mock_client.get_available_slots.side_effect = error

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
        trace_id="test-trace-004",
    )

    assert result.ok is False
    assert result.error.code == "INVALID_STATE_TRANSITION"
    assert result.error.retryable is False

@pytest.mark.asyncio
async def test_execute_grpc_tool_invalid_input():
    mock_client = AsyncMock(
        spec=["get_available_slots"],
    )
    mock_client.get_available_slots.side_effect = ValueError(
        "Invalid date format"
    )

    result = await execute_grpc_tool(
        grpc_client=mock_client,
        work_order_id=100,
        target_date="invalid-date",
        context=CONTEXT,
        service_key=KEY,
        trace_id="test-trace-005",
    )

    assert result.ok is False
    assert result.error.code == "INVALID_INPUT"
    assert result.error.retryable is False