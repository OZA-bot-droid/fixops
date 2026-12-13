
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
    monkeypatch.setenv("WORKORDER_GRPC_ENABLED", "true")
    monkeypatch.setenv("BOOKING_TOOLS_ENABLED", "true")
    monkeypatch.setenv(
        "WORKORDER_GRPC_TARGET",
        "workorder:9093",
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


# 1. 예약 가능 시간 조회 성공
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
            booking.grpc.aio,
            "insecure_channel",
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

        result = await booking.execute_booking(
            work_order_id=26,
            target_date="2026-12-09",
            headers=make_context().headers,
        )

        assert result["ok"] is True
        assert result["toolName"] == "get_available_slots"
        assert result["traceId"]

        assert result["meta"]["sourceService"] == "workorder"
        assert result["meta"]["resourceId"] == "26"
        assert result["meta"]["organizationId"] == 1
        assert result["meta"]["complexId"] == 3
        assert result["meta"]["visibility"] == "complex"
        assert result["meta"]["operation"] == "BOOKING_WRITE"

        assert len(result["data"]["slots"]) == 1

        assert result["data"]["slots"][0] == {
            "startAt": "2026-12-09T00:00:00Z",
            "endAt": "2026-12-09T01:00:00Z",
        }

        channel_factory.assert_called_once_with(
            "workorder:9093",
            options=(
                ("grpc.enable_http_proxy", 0),
                ("grpc.max_receive_message_length", 512 * 1024),
            ),
        )

        executor.assert_awaited_once()

        kwargs = executor.await_args.kwargs

        assert kwargs["work_order_id"] == 26
        assert kwargs["target_date"] == "2026-12-09"

        context = kwargs["context"]

        assert context.access_token == "test-token"
        assert context.organization_id == 1
        assert context.complex_id == 3

        assert kwargs["service_key"] == GRPC_KEY

        channel.__aenter__.assert_awaited_once()
        channel.__aexit__.assert_awaited_once()


# 2. 잘못된 MCP 서비스 키
@pytest.mark.asyncio
async def test_booking_tool_invalid_service_key():

    with patch.object(
        booking.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await booking.execute_booking(
            work_order_id=26,
            target_date="2026-12-09",
            headers=make_context(key="invalid").headers,
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "UNAUTHENTICATED"
    assert result["error"]["retryable"] is False

    channel_factory.assert_not_called()


# 3. 잘못된 날짜
@pytest.mark.asyncio
async def test_booking_tool_invalid_date():

    with patch.object(
        booking.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await booking.execute_booking(
            work_order_id=26,
            target_date="2026-02-30",
            headers=make_context().headers,
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "INVALID_INPUT"
    assert result["error"]["retryable"] is False

    channel_factory.assert_not_called()


# 4. 잘못된 gRPC 연결 설정
@pytest.mark.asyncio
async def test_booking_tool_invalid_grpc_config(monkeypatch):

    monkeypatch.setenv(
        "WORKORDER_GRPC_TARGET",
        "invalid.example:9093",
    )

    get_settings.cache_clear()

    with patch.object(
        booking.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await booking.execute_booking(
            work_order_id=26,
            target_date="2026-12-09",
            headers=make_context().headers,
        )

    assert result["ok"] is False
    assert result["error"]["code"] == "DEPENDENCY_UNAVAILABLE"
    assert result["error"]["retryable"] is True

    channel_factory.assert_not_called()


# 5. gRPC 호출 실패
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
            booking.grpc.aio,
            "insecure_channel",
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

        result = await booking.execute_booking(
            work_order_id=26,
            target_date="2026-12-09",
            headers=make_context().headers,
        )

        executor.assert_awaited_once()
        channel.__aexit__.assert_awaited_once()

    assert result["ok"] is False
    assert result["error"]["code"] == "ORG_ACCESS_DENIED"
    assert result["error"]["retryable"] is False
