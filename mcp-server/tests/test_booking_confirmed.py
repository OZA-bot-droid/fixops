import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from app.tools import booking_confirmed


class Registry:
    def tool(self):
        def bind(function):
            self.call = function
            return function
        return bind


class ConfirmedToolTest(unittest.IsolatedAsyncioTestCase):
    async def test_private_gateway_passes_confirmation_and_key(self):
        registry = Registry()
        booking_confirmed.register(registry)
        ctx = SimpleNamespace(headers={"authorization":"Bearer example"})
        with patch.object(booking_confirmed, "get_settings", return_value=SimpleNamespace(booking_tools_enabled=True)), \
             patch.object(booking_confirmed, "execute_approved_booking", AsyncMock(return_value={"ok":True})) as execute:
            await registry.call("cancel_schedule", "token", "key", scheduleId=99, reason="취소", ctx=ctx)
            execute.assert_awaited_once_with("cancel_schedule", headers=ctx.headers, confirmation_token="token",
                                            idempotency_key="key", schedule_id=99, reason="취소")

    async def test_invalid_combination_does_not_dispatch(self):
        registry = Registry()
        booking_confirmed.register(registry)
        with patch.object(booking_confirmed, "get_settings", return_value=SimpleNamespace(booking_tools_enabled=True)), \
             patch.object(booking_confirmed, "execute_approved_booking", AsyncMock()) as execute:
            result = await registry.call("cancel_schedule", "token", "key", workOrderId=42, scheduleId=99,
                                         reason="취소", ctx=SimpleNamespace(headers={}))
            self.assertEqual(result["error"]["code"],"INVALID_INPUT")
            execute.assert_not_awaited()
