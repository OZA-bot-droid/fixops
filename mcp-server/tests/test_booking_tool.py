
# Booking Tool 단위 테스트


from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock, patch

import pytest

from app.core.config import get_settings

from app.schemas.tool_result import (
    build_tool_success,
    build_tool_failure,
)

from app.tools import booking


MCP_KEY = "k" * 48
GRPC_KEY = "g" * 48


@pytest.fixture(autouse=True)
def settings_fixture(monkeypatch):

    monkeypatch.setenv("MCP_SERVICE_KEY", MCP_KEY)
    monkeypatch.setenv(
        "WORKORDER_GRPC_SERVICE_KEY",
        GRPC_KEY,
    )

    get_settings.cache_clear()

    yield

    get_settings.cache_clear()


def make_context(*, key=MCP_KEY):

    return SimpleNamespace(
        headers={
            "x-fixops-mcp-key": key,
            "authorization": "Bearer test-token",
            "x-organization-id": "1",
            "x-complex-id": "3",
        },
    )


@pytest.mark.asyncio
async def test_booking_tool_success():

    grpc_result = build_tool_success(
        tool_name="get_available_slots",
        data={
            "workOrderId": 26,
            "date": "2026-12-09",
            "checkedAt": "2026-12-08T03:10:40Z",
            "slots": [
                {
                    "slotId": "slot-001",
                    "startAt": "2026-12-09T00:00:00Z",
                    "endAt": "2026-12-09T01:00:00Z",
                },
            ],
        },
        trace_id="test-trace",
    )

    with (
        patch.object(
            booking,
            "create_schedule_grpc_channel",
        ) as channel_factory,
        patch.object(
            booking.schedule_pb2_grpc,
            "ScheduleQueryServiceStub",
        ),
        patch.object(
            booking,
            "ScheduleGrpcClient",
        ),
        patch.object(
            booking,
            "execute_grpc_tool",
            new_callable=AsyncMock,
        ) as executor,
    ):

        channel = MagicMock()
        channel.__aenter__ = AsyncMock(
            return_value=channel,
        )
        channel.__aexit__ = AsyncMock(
            return_value=False,
        )

        channel_factory.return_value = channel

        executor.return_value = grpc_result

        result = await booking.get_available_slots(
            workOrderId=26,
            date="2026-12-09",
            ctx=make_context(),
        )

        assert result["ok"] is True

        assert result["meta"]["sourceService"] == "workorder"
        assert result["meta"]["resourceId"] == "workorder:26"
        assert len(result["data"]["slots"]) == 1

        executor.assert_awaited_once()

        kwargs = executor.await_args.kwargs

        assert kwargs["work_order_id"] == 26
        assert kwargs["target_date"] == "2026-12-09"
        assert kwargs["bearer"] == "Bearer test-token"
        assert kwargs["organization_id"] == 1
        assert kwargs["complex_id"] == 3

        channel.__aexit__.assert_awaited_once()


@pytest.mark.asyncio
async def test_booking_tool_invalid_service_key():

    with patch.object(
        booking,
        "create_schedule_grpc_channel",
    ) as channel_factory:

        result = await booking.get_available_slots(
            workOrderId=26,
            date="2026-12-09",
            ctx=make_context(key="invalid"),
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "UNAUTHENTICATED"

    channel_factory.assert_not_called()


@pytest.mark.asyncio
async def test_booking_tool_invalid_date():

    with patch.object(
        booking,
        "create_schedule_grpc_channel",
    ) as channel_factory:

        result = await booking.get_available_slots(
            workOrderId=26,
            date="2026-02-30",
            ctx=make_context(),
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "INVALID_INPUT"

    channel_factory.assert_not_called()


@pytest.mark.asyncio
async def test_booking_tool_invalid_grpc_config():

    with patch.object(
        booking,
        "create_schedule_grpc_channel",
        side_effect=ValueError("Internal configuration"),
    ):

        result = await booking.get_available_slots(
            workOrderId=26,
            date="2026-12-09",
            ctx=make_context(),
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "DEPENDENCY_UNAVAILABLE"
    assert result["error"]["retryable"] is False


@pytest.mark.asyncio
async def test_booking_tool_grpc_failure():

    grpc_result = build_tool_failure(
        tool_name="get_available_slots",
        code="ORG_ACCESS_DENIED",
        retryable=False,
        trace_id="test-trace",
    )

    with (
        patch.object(
            booking,
            "create_schedule_grpc_channel",
        ) as channel_factory,
        patch.object(
            booking.schedule_pb2_grpc,
            "ScheduleQueryServiceStub",
        ),
        patch.object(
            booking,
            "ScheduleGrpcClient",
        ),
        patch.object(
            booking,
            "execute_grpc_tool",
            new_callable=AsyncMock,
        ) as executor,
    ):

        channel = MagicMock()
        channel.__aenter__ = AsyncMock(return_value=channel)
        channel.__aexit__ = AsyncMock(return_value=False)

        channel_factory.return_value = channel

        executor.return_value = grpc_result

        result = await booking.get_available_slots(
            workOrderId=26,
            date="2026-12-09",
            ctx=make_context(),
        )

        channel.__aexit__.assert_awaited_once()

    assert result["ok"] is False
    assert result["error"]["code"] == "ORG_ACCESS_DENIED"
    assert result["error"]["retryable"] is False
