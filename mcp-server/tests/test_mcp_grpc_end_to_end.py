
from typing import Any

import grpc
import pytest
import pytest_asyncio
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48


from mcp.client import Client
from mcp.server.mcpserver import MCPServer

from app.clients.schedule_grpc_client import ScheduleGrpcClient
from app.core.mcp_result_adapter import to_mcp_result
from app.services.schedule_grpc_executor import execute_grpc_tool

from fixops.schedule.v1 import (
    schedule_pb2,
    schedule_pb2_grpc,
)


TEST_SERVICE_KEY = "a" * 43
TEST_DATE = "2026-12-09"
TEST_BEARER = "Bearer test-token"


class FakeScheduleService(
    schedule_pb2_grpc.ScheduleQueryServiceServicer
):

    async def GetAvailableSlots(self, request, context):
<<<<<<< HEAD

        metadata = dict(context.invocation_metadata())

        # 서비스 인증 확인
        if (
            metadata.get("x-fixops-service-key")
            != TEST_SERVICE_KEY
        ):
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid service key",
            )

        if metadata.get("x-fixops-service") != "mcp":
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid service",
            )

        # 사용자 인증 확인
        if metadata.get("authorization") != TEST_BEARER:
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid authorization",
            )

        # 조직 및 단지 Metadata 확인
        if (
            metadata.get("x-organization-id") != "1"
            or metadata.get("x-complex-id") != "3"
        ):
            await context.abort(
                grpc.StatusCode.PERMISSION_DENIED,
                "Internal scope details",
            )

        # 접근 권한 오류 테스트
=======
        metadata = dict(context.invocation_metadata())
        if metadata.get("x-fixops-service-key")!=KEY or metadata.get("authorization")!="Bearer test-token":
            await context.abort(grpc.StatusCode.UNAUTHENTICATED,"Missing delegation")
>>>>>>> feature/bigchange
        if request.work_order_id == 101:
            await context.abort(
                grpc.StatusCode.PERMISSION_DENIED,
                "Internal permission details",
            )

<<<<<<< HEAD
        # 의존 서비스 오류 테스트
=======
>>>>>>> feature/bigchange
        if request.work_order_id == 102:
            await context.abort(
                grpc.StatusCode.UNAVAILABLE,
                "Internal database details",
            )

        return schedule_pb2.AvailabilityResponse(
            work_order_id=request.work_order_id,
            date=request.date,
            time_zone="Asia/Seoul",
            duration_minutes=60,
            slot_interval_minutes=30,
            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at=f"{request.date}T00:00:00Z",
                    end_at=f"{request.date}T01:00:00Z",
                ),
            ],
<<<<<<< HEAD
            checked_at="2026-12-08T08:00:00Z",
=======
            checked_at="2026-11-22T08:00:00Z",
            work_order_id=request.work_order_id, date=request.date,
            time_zone="Asia/Seoul", duration_minutes=60, slot_interval_minutes=30,
>>>>>>> feature/bigchange
        )


@pytest_asyncio.fixture
async def grpc_server_address():

    server = grpc.aio.server()

    schedule_pb2_grpc.add_ScheduleQueryServiceServicer_to_server(
        FakeScheduleService(),
        server,
    )

    port = server.add_insecure_port("127.0.0.1:0")

    assert port > 0

    await server.start()

    try:
        yield f"127.0.0.1:{port}"

    finally:
        await server.stop(grace=0)


async def call_test_mcp_tool(
    grpc_server_address: str,
    work_order_id: int,
):

    async with grpc.aio.insecure_channel(
        grpc_server_address,
    ) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel
        )

        grpc_client = ScheduleGrpcClient(
            stub,
            service_key=TEST_SERVICE_KEY,
            timeout=2.0,
        )

        server = MCPServer("FixOps End-to-End Test")

        @server.tool()
        async def get_test_slots() -> dict[str, Any]:

            result = await execute_grpc_tool(
                grpc_client=grpc_client,
                work_order_id=work_order_id,
<<<<<<< HEAD
                target_date=TEST_DATE,
                bearer=TEST_BEARER,
                organization_id=1,
                complex_id=3,
=======
                target_date="2026-12-01",
                context=CONTEXT,
                service_key=KEY,
>>>>>>> feature/bigchange
                trace_id="test-trace-e2e",
            )

            return to_mcp_result(result)

        async with Client(server) as client:

            return await client.call_tool(
                "get_test_slots",
                {},
            )


@pytest.mark.asyncio
async def test_mcp_grpc_e2e_success(
    grpc_server_address,
):

    response = await call_test_mcp_tool(
        grpc_server_address,
        work_order_id=100,
    )

    assert response.is_error is False
    assert response.structured_content is not None

    data = response.structured_content

    assert data["ok"] is True
    assert data["toolName"] == "get_available_slots"
    assert data["traceId"] == "test-trace-e2e"

    assert data["data"]["workOrderId"] == 100
    assert data["data"]["date"] == TEST_DATE
    assert data["data"]["timeZone"] == "Asia/Seoul"
    assert data["data"]["durationMinutes"] == 60
    assert data["data"]["slotIntervalMinutes"] == 30

    assert len(data["data"]["slots"]) == 1

    assert (
        data["data"]["slots"][0]["slotId"]
        == "slot-001"
    )


@pytest.mark.parametrize(
    "work_order_id, expected_code, expected_retryable",
    [
        (101, "ORG_ACCESS_DENIED", False),
        (102, "DEPENDENCY_UNAVAILABLE", True),
    ],
)
@pytest.mark.asyncio
async def test_mcp_grpc_e2e_failure(
    grpc_server_address,
    work_order_id,
    expected_code,
    expected_retryable,
):

    response = await call_test_mcp_tool(
        grpc_server_address,
        work_order_id=work_order_id,
    )

    assert response.is_error is True

    error_text = " ".join(
        item.text
        for item in response.content
        if item.type == "text"
    )

    assert expected_code in error_text

    assert (
        f'"retryable": {str(expected_retryable).lower()}'
        in error_text
    )

    assert "test-trace-e2e" in error_text

    # 내부 서버 오류 메시지 노출 방지
    assert "Internal permission details" not in error_text
    assert "Internal database details" not in error_text
