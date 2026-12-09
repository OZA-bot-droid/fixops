from typing import Any
from unittest.mock import AsyncMock

import grpc
import pytest

from mcp.client import Client
from mcp.server.mcpserver import MCPServer

from app.core.mcp_result_adapter import to_mcp_result
from app.services.schedule_grpc_executor import execute_grpc_tool

from fixops.schedule.v1 import schedule_pb2
<<<<<<< HEAD
from app.clients.schedule_grpc_client import ScheduleGrpcClient
=======
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48


>>>>>>> feature/bigchange

@pytest.mark.asyncio
async def test_mcp_grpc_success():
    # 가상의 WorkOrder gRPC 응답
    grpc_response = schedule_pb2.AvailabilityResponse(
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
            schedule_pb2.AvailableSlot(
                slot_id="slot-002",
                start_at="2026-12-09T01:00:00Z",
                end_at="2026-12-09T02:00:00Z",
            ),
        ],
<<<<<<< HEAD
        checked_at="2026-12-08T08:00:00Z",
=======
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
>>>>>>> feature/bigchange
    )

    mock_grpc_client = AsyncMock(spec=ScheduleGrpcClient,)
    mock_grpc_client.get_available_slots.return_value = grpc_response

    server = MCPServer("FixOps gRPC Integration Test")

    @server.tool()
    async def get_test_slots() -> dict[str, Any]:
        result = await execute_grpc_tool(
            grpc_client=mock_grpc_client,
<<<<<<< HEAD
            work_order_id=3,
            target_date="2026-12-09",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
=======
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
>>>>>>> feature/bigchange
            trace_id="test-trace-001",
        )

        return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "get_test_slots",
            {},
        )

    assert response.is_error is False
    assert response.structured_content is not None

    data = response.structured_content

    assert data["ok"] is True
    assert data["toolName"] == "get_available_slots"
    assert data["traceId"] == "test-trace-001"
    assert len(data["data"]["slots"]) == 2
    assert data["data"]["slots"][0]["slotId"] == "slot-001"
    assert data["data"]["slots"][1]["slotId"] == "slot-002"
    assert data["data"]["workOrderId"] == 3
    assert data["data"]["date"] == "2026-12-09"
    assert data["data"]["timeZone"] == "Asia/Seoul"
    assert data["data"]["durationMinutes"] == 60
    assert data["data"]["slotIntervalMinutes"] == 30

    mock_grpc_client.get_available_slots.assert_awaited_once_with(
<<<<<<< HEAD
        work_order_id=3,
        target_date="2026-12-09",
        bearer="Bearer test-token",
        organization_id=1,
        complex_id=3,
=======
        work_order_id=100,
        target_date="2026-12-01",
        context=CONTEXT,
        service_key=KEY,
>>>>>>> feature/bigchange
    )


@pytest.mark.asyncio
async def test_mcp_grpc_empty_slots():
    grpc_response = schedule_pb2.AvailabilityResponse(
        slots=[],
        checked_at="2026-11-22T08:00:00Z",
        work_order_id=100, date="2026-12-01", time_zone="Asia/Seoul",
        duration_minutes=60, slot_interval_minutes=30,
    )

    mock_grpc_client = AsyncMock(spec=ScheduleGrpcClient,)
    mock_grpc_client.get_available_slots.return_value = grpc_response

    server = MCPServer("FixOps gRPC Integration Test")

    @server.tool()
    async def get_test_slots() -> dict[str, Any]:
        result = await execute_grpc_tool(
            grpc_client=mock_grpc_client,
<<<<<<< HEAD
            work_order_id=3,
            target_date="2026-12-09",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
            trace_id="test-trace-003",
=======
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
            trace_id="test-trace-002",
>>>>>>> feature/bigchange
        )

        return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "get_test_slots",
            {},
        )

    assert response.is_error is False
    assert response.structured_content is not None
    assert response.structured_content["data"]["slots"] == []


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
async def test_mcp_grpc_failure(
    status_code: grpc.StatusCode,
    expected_code: str,
    retryable: bool,
):
    # 실제 gRPC 오류 객체를 모방
    error = grpc.aio.AioRpcError(
        code=status_code,
        initial_metadata=None,
        trailing_metadata=None,
        details="Test gRPC failure",
    )

    mock_grpc_client = AsyncMock(spec=ScheduleGrpcClient,)
    mock_grpc_client.get_available_slots.side_effect = error

    server = MCPServer("FixOps gRPC Integration Test")

    @server.tool()
    async def get_test_slots() -> dict[str, Any]:
        result = await execute_grpc_tool(
            grpc_client=mock_grpc_client,
<<<<<<< HEAD
            work_order_id=3,
            target_date="2026-12-09",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
=======
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
>>>>>>> feature/bigchange
            trace_id="test-trace-003",
        )

        return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "get_test_slots",
            {},
        )

    assert response.is_error is True

    error_text = " ".join(
        item.text
        for item in response.content
        if item.type == "text"
    )

    assert expected_code in error_text
    assert "test-trace-003" in error_text
    assert f'"retryable": {str(retryable).lower()}' in error_text

    # 원본 gRPC 내부 오류 메시지는 MCP 결과에 노출하지 않음
    assert "Test gRPC failure" not in error_text