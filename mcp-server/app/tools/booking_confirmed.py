"""Private command gateway. Never registered in the AI agent's read Tool catalog."""
from typing import Annotated, Any, Literal

from mcp.server.mcpserver import Context
from pydantic import Field

from app.core.config import get_settings
from app.services.booking_grpc_executor import execute_approved_booking

Id = Annotated[int, Field(strict=True, gt=0, le=2**63-1)]


def register(mcp: Any):
    @mcp.tool()
    async def execute_confirmed_booking(
        operation: Literal["create_schedule", "cancel_schedule"],
        confirmationToken: Annotated[str, Field(min_length=1, max_length=1024)],
        idempotencyKey: Annotated[str, Field(min_length=1, max_length=200)],
        workOrderId: Id | None = None,
        scheduleId: Id | None = None,
        startAt: str | None = None,
        endAt: str | None = None,
        reason: Annotated[str, Field(max_length=1000)] | None = None,
        *, ctx: Context,
    ) -> dict:
        """Internal only. Requires Java-verifiable user's confirmation token."""
        settings = get_settings()
        # Existing query/command executor independently verifies MCP delegation.
        if not getattr(settings, "booking_tools_enabled", False):
            return {"ok": False, "error": {"code": "DEPENDENCY_UNAVAILABLE", "retryable": False}}
        if operation == "create_schedule" and workOrderId is not None and scheduleId is None and startAt and endAt:
            args = dict(work_order_id=workOrderId, start_at=startAt, end_at=endAt, reason=reason)
        elif operation == "cancel_schedule" and scheduleId is not None and workOrderId is None and startAt is None and endAt is None and reason:
            args = dict(schedule_id=scheduleId, reason=reason)
        else:
            return {"ok": False, "error": {"code": "INVALID_INPUT", "retryable": False}}
        return await execute_approved_booking(operation, headers=ctx.headers,
                                               confirmation_token=confirmationToken,
                                               idempotency_key=idempotencyKey, **args)
