from types import SimpleNamespace
from unittest.mock import AsyncMock
import pytest
from app.tools import booking
from app.schemas.tool_result import build_tool_success, build_tool_failure

HEADERS={"Authorization":"Bearer fixture","X-FixOps-MCP-Key":"a"*48,"X-Organization-Id":"20","X-Complex-Id":"30"}
def settings(**kw):
    return SimpleNamespace(**(dict(mcp_service_key="a"*48,workorder_grpc_enabled=True,booking_tools_enabled=True,
        workorder_grpc_service_key="b"*48,workorder_grpc_target="workorder:9093")|kw))

@pytest.mark.asyncio
@pytest.mark.parametrize("changes,headers,code",[
    ({},{},"UNAUTHENTICATED"),({"workorder_grpc_enabled":False},HEADERS,"DEPENDENCY_UNAVAILABLE"),
    ({"booking_tools_enabled":False},HEADERS,"DEPENDENCY_UNAVAILABLE"),
    ({"workorder_grpc_target":"evil.example:9093"},HEADERS,"DEPENDENCY_UNAVAILABLE"),
    ({"workorder_grpc_service_key":""},HEADERS,"DEPENDENCY_UNAVAILABLE")])
async def test_no_rpc_on_invalid_settings(monkeypatch,changes,headers,code):
    monkeypatch.setattr(booking,"get_settings",lambda:settings(**changes))
    rpc=AsyncMock()
    monkeypatch.setattr(booking,"execute_grpc_tool",rpc)
    result=await booking.execute_booking(81,"2026-12-21",headers)
    assert result["error"]["code"]==code
    rpc.assert_not_awaited()

@pytest.mark.asyncio
async def test_adapter_envelope_and_delegated_transport(monkeypatch):
    monkeypatch.setattr(booking,"get_settings",settings)
    rpc=AsyncMock(return_value=build_tool_success(tool_name="get_available_slots",trace_id="fixture",data={
        "workOrderId":81,"date":"2026-12-21","checkedAt":"2026-12-09T00:00:00Z",
        "slots":[{"slotId":"private","startAt":"2026-12-21T00:00:00Z","endAt":"2026-12-21T01:00:00Z"}]}))
    monkeypatch.setattr(booking,"execute_grpc_tool",rpc)
    result=await booking.execute_booking(81,"2026-12-21",HEADERS)
    assert result["ok"] and result["meta"]["operation"]=="BOOKING_WRITE"
    assert result["meta"]["resourceId"]=="81" and result["meta"]["complexId"]==30
    assert "slotId" not in result["data"]["slots"][0]
    assert rpc.call_args.kwargs["context"].access_token=="fixture"
    assert rpc.call_args.kwargs["service_key"]=="b"*48
    rpc.return_value=build_tool_failure(tool_name="get_available_slots",trace_id="fixture",code="ORG_ACCESS_DENIED",retryable=False)
    assert (await booking.execute_booking(81,"2026-12-21",HEADERS))["error"]["code"]=="ORG_ACCESS_DENIED"
