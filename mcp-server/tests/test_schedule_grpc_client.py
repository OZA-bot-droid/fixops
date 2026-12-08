from unittest.mock import AsyncMock

import pytest

from app.clients.schedule_grpc_client import ScheduleGrpcClient
from fixops.schedule.v1 import schedule_pb2


TEST_KEY = "test-only-" + ("a" * 43)


@pytest.fixture
def mock_stub():
    stub = type("MockStub", (), {})()
    stub.GetAvailableSlots = AsyncMock()
    return stub


@pytest.fixture
def grpc_client(mock_stub):

    return ScheduleGrpcClient(
        mock_stub,
        service_key=TEST_KEY,
        timeout=2.0,
    )


@pytest.mark.asyncio
async def test_get_available_slots_success(grpc_client, mock_stub,):
    mock_stub.GetAvailableSlots.return_value = (
        schedule_pb2.AvailabilityResponse(
            work_order_id=3,
            date="2026-12-08",
            time_zone="Asia/Seoul",
            duration_minutes=60,
            slot_interval_minutes=30,

            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at="2026-12-08T00:00:00Z",
                    end_at="2026-12-08T01:00:00Z",
                ),
            ],

            checked_at="2026-12-07T09:00:00Z",
        )
    )

#     client = ScheduleGrpcClient(mock_stub)

    result = await grpc_client.get_available_slots(
        work_order_id=3,
        target_date="2026-12-08",
        bearer="Bearer test-token",
        organization_id=1,
        complex_id=3,
    )


    assert result.work_order_id == 3
    assert len(result.slots) == 1
    assert result.slots[0].slot_id == "slot-001"

    mock_stub.GetAvailableSlots.assert_awaited_once()

    args, kwargs = mock_stub.GetAvailableSlots.await_args

    request = args[0]

    assert request.work_order_id == 3
    assert request.date == "2026-12-08"
    assert kwargs["timeout"] == 2.0

    metadata = dict(kwargs["metadata"])
    assert metadata["authorization"] == "Bearer test-token"
    assert metadata["x-fixops-service"] == "mcp"
    assert metadata["x-fixops-service-key"] == TEST_KEY
    assert metadata["x-organization-id"] == "1"
    assert metadata["x-complex-id"] == "3"


@pytest.mark.asyncio
async def test_invalid_work_order_id(grpc_client, mock_stub, ):

    with pytest.raises(ValueError):
        await grpc_client.get_available_slots(
            work_order_id=0,
            target_date="2026-12-08",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()


# @pytest.mark.asyncio
# async def test_invalid_asset_id(mock_stub):
#     client = ScheduleGrpcClient(mock_stub)
#
#     with pytest.raises(ValueError):
#         await client.get_available_slots(
#             asset_id=0,
#             target_date="2026-12-01",
#             duration_minutes=60,
#         )
#
#     mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_invalid_date(grpc_client, mock_stub):
#     client = ScheduleGrpcClient(mock_stub)

    with pytest.raises(ValueError):
        await grpc_client.get_available_slots(
            work_order_id=3,
            target_date="2026-02-30",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
        )


    mock_stub.GetAvailableSlots.assert_not_awaited()


# @pytest.mark.asyncio
# async def test_invalid_duration(mock_stub):
#     client = ScheduleGrpcClient(mock_stub)
#
#     with pytest.raises(ValueError):
#         await client.get_available_slots(
#             asset_id=100,
#             target_date="2026-12-01",
#             duration_minutes=0,
#         )
#
#     mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_invalid_bearer(grpc_client,mock_stub, ):

    with pytest.raises(ValueError):

        await grpc_client.get_available_slots(
            work_order_id=3,
            target_date="2026-12-08",
            bearer="",
            organization_id=1,
            complex_id=3,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_without_complex_id(grpc_client, mock_stub,):

    await grpc_client.get_available_slots(
        work_order_id=3,
        target_date="2026-12-08",
        bearer="Bearer test-token",
        organization_id=2,
        complex_id=None,
    )

    _, kwargs = mock_stub.GetAvailableSlots.await_args

    metadata = dict(kwargs["metadata"])

    assert "x-complex-id" not in metadata


def test_invalid_service_key(mock_stub):

    with pytest.raises(ValueError):
        ScheduleGrpcClient(
            mock_stub,
            service_key="short",
        )