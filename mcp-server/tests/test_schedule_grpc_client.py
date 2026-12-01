from unittest.mock import AsyncMock

import pytest

from app.clients.schedule_grpc_client import ScheduleGrpcClient
from fixops.schedule.v1 import schedule_pb2


@pytest.fixture
def mock_stub():
    stub = type("MockStub", (), {})()
    stub.GetAvailableSlots = AsyncMock()
    return stub


@pytest.mark.asyncio
async def test_get_available_slots_success(mock_stub):
    mock_stub.GetAvailableSlots.return_value = (
        schedule_pb2.AvailabilityResponse(
            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at="2026-12-01T09:00:00Z",
                    end_at="2026-12-01T10:00:00Z",
                ),
                schedule_pb2.AvailableSlot(
                    slot_id="slot-002",
                    start_at="2026-12-01T10:00:00Z",
                    end_at="2026-12-01T11:00:00Z",
                ),
            ],
            checked_at="2026-11-22T08:00:00Z",
        )
    )

    client = ScheduleGrpcClient(mock_stub)

    result = await client.get_available_slots(
        asset_id=100,
        target_date="2026-12-01",
        duration_minutes=60,
    )

    assert len(result.slots) == 2
    assert result.slots[0].slot_id == "slot-001"

    mock_stub.GetAvailableSlots.assert_awaited_once()

    args, kwargs = mock_stub.GetAvailableSlots.await_args

    request = args[0]

    assert request.asset_id == 100
    assert request.date == "2026-12-01"
    assert request.duration_minutes == 60
    assert kwargs["timeout"] == 2.0


@pytest.mark.asyncio
async def test_invalid_asset_id(mock_stub):
    client = ScheduleGrpcClient(mock_stub)

    with pytest.raises(ValueError):
        await client.get_available_slots(
            asset_id=0,
            target_date="2026-12-01",
            duration_minutes=60,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_invalid_date(mock_stub):
    client = ScheduleGrpcClient(mock_stub)

    with pytest.raises(ValueError):
        await client.get_available_slots(
            asset_id=100,
            target_date="2026-02-30",
            duration_minutes=60,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_invalid_duration(mock_stub):
    client = ScheduleGrpcClient(mock_stub)

    with pytest.raises(ValueError):
        await client.get_available_slots(
            asset_id=100,
            target_date="2026-12-01",
            duration_minutes=0,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()