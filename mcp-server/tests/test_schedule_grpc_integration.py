import grpc
import pytest
import pytest_asyncio
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48


from app.clients.schedule_grpc_client import ScheduleGrpcClient

from fixops.schedule.v1 import (
    schedule_pb2,
    schedule_pb2_grpc,
)


class FakeScheduleService(
    schedule_pb2_grpc.ScheduleQueryServiceServicer
):
    async def GetAvailableSlots(self, request, context):
        metadata = dict(context.invocation_metadata())
        if any(metadata.get(k)!=v for k,v in {
            "authorization":"Bearer test-token","x-fixops-service":"mcp",
            "x-fixops-service-key":KEY,"x-organization-id":"12","x-complex-id":"34",
        }.items()):
            await context.abort(grpc.StatusCode.UNAUTHENTICATED,"Missing delegation")
        if request.work_order_id == 999:
            await context.abort(
                grpc.StatusCode.NOT_FOUND,
                "WorkOrder not found",
            )

        return schedule_pb2.AvailabilityResponse(
            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at="2026-12-01T09:00:00Z",
                    end_at="2026-12-01T10:00:00Z",
                )
            ],
            checked_at="2026-11-22T08:00:00Z",
            work_order_id=request.work_order_id, date=request.date,
            time_zone="Asia/Seoul", duration_minutes=60, slot_interval_minutes=30,
        )


@pytest_asyncio.fixture
async def grpc_server():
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


@pytest.mark.asyncio
async def test_real_grpc_channel_success(grpc_server):
    async with grpc.aio.insecure_channel(grpc_server) as channel:
        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(channel)
        client = ScheduleGrpcClient(stub)

        response = await client.get_available_slots(
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
        )

    assert len(response.slots) == 1
    assert response.slots[0].slot_id == "slot-001"
    assert response.checked_at == "2026-11-22T08:00:00Z"


@pytest.mark.asyncio
async def test_real_grpc_channel_not_found(grpc_server):
    async with grpc.aio.insecure_channel(grpc_server) as channel:
        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(channel)
        client = ScheduleGrpcClient(stub)

        with pytest.raises(grpc.aio.AioRpcError) as exc_info:
            await client.get_available_slots(
                work_order_id=999,
                target_date="2026-12-01",
                context=CONTEXT,
                service_key=KEY,
            )

    assert exc_info.value.code() == grpc.StatusCode.NOT_FOUND