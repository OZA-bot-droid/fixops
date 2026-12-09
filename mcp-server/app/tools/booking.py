"""Read-only booking availability MCP adapter. No mutation or REST fallback."""
from datetime import date
import re
from typing import Annotated, Any
from uuid import uuid4
import grpc
from pydantic import Field
from mcp.server.mcpserver import Context
from app.core.config import get_settings
from app.core.delegation import parse_delegation
from app.clients.schedule_grpc_client import ScheduleGrpcClient, build_metadata
from app.services.schedule_grpc_executor import execute_grpc_tool
from app.schemas.tool_result import ToolFailure
from fixops.schedule.v1 import schedule_pb2_grpc
from app.tools.workorder import _error

async def execute_booking(work_order_id, target_date, headers):
    settings = get_settings()
    context = parse_delegation(headers, settings.mcp_service_key)
    if context is None:
        return _error("UNAUTHENTICATED")
    if not settings.workorder_grpc_enabled or not getattr(settings, "booking_tools_enabled", False):
        return _error("DEPENDENCY_UNAVAILABLE")
    if (type(work_order_id) is not int or not 0 < work_order_id <= 2**63-1
            or not isinstance(target_date, str)
            or not re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", target_date)):
        return _error("INVALID_INPUT")
    try:
        date.fromisoformat(target_date)
    except ValueError:
        return _error("INVALID_INPUT")
    try:
        key = settings.workorder_grpc_service_key
        build_metadata(context, key)
        target = settings.workorder_grpc_target
        match = re.fullmatch(r"(?:workorder|localhost|127\.0\.0\.1):([0-9]{1,5})", target)
        if not match or not 1 <= int(match[1]) <= 65535:
            raise ValueError("Invalid internal gRPC target")
        async with grpc.aio.insecure_channel(target, options=(
            ("grpc.enable_http_proxy", 0), ("grpc.max_receive_message_length", 512*1024),
        )) as channel:
            result = await execute_grpc_tool(
                grpc_client=ScheduleGrpcClient(schedule_pb2_grpc.ScheduleQueryServiceStub(channel)),
                work_order_id=work_order_id, target_date=target_date, context=context,
                service_key=key, trace_id=str(uuid4()),
            )
        if isinstance(result, ToolFailure):
            return _error(result.error.code)
        # Slot IDs are opaque implementation details; never expose them to the model.
        data = dict(result.data)
        data["slots"] = [{"startAt": s["startAt"], "endAt": s["endAt"]} for s in data["slots"]]
        return {"ok": True, "data": data, "meta": {
            "sourceService": "workorder", "visibility": "complex" if context.complex_id is not None else "organization",
            "resourceId": str(work_order_id), "checkedAt": data["checkedAt"],
            "organizationId": context.organization_id, "complexId": context.complex_id,
            "operation": "BOOKING_WRITE",
        }}
    except (grpc.RpcError, ValueError, TypeError, KeyError, AttributeError):
        return _error("DEPENDENCY_UNAVAILABLE")

def register(mcp: Any):
    @mcp.tool()
    async def get_available_slots(
        workOrderId: Annotated[int, Field(gt=0, le=2**63-1, strict=True)],
        date: Annotated[str, Field(pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")],
        *, ctx: Context,
    ) -> dict[str, Any]:
        """조회 권한이 있는 작업의 방문 가능 시간 후보를 조회한다. 예약 확정 기능은 아니다."""
        return await execute_booking(workOrderId, date, ctx.headers)
