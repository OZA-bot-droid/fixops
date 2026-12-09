import json
from types import SimpleNamespace
from unittest.mock import AsyncMock
import pytest
from fastapi import HTTPException
from app.agent.tools import booking_tools as b
from app.schemas.auth import VerifiedUserContext

TECH=VerifiedUserContext(member_id=5,organization_id=20,role="TECHNICIAN")
def payload():
    return {"ok":True,"data":{"workOrderId":81,"date":"2026-12-21","checkedAt":"2026-12-09T00:00:00Z",
        "timeZone":"Asia/Seoul","durationMinutes":60,"slotIntervalMinutes":30,"unavailableReason":None,
        "slots":[{"startAt":"2026-12-21T00:00:00Z","endAt":"2026-12-21T01:00:00Z"}]},
        "meta":{"sourceService":"workorder","visibility":"complex","resourceId":"81","organizationId":20,
        "complexId":30,"operation":"BOOKING_WRITE","checkedAt":"2026-12-09T00:00:00Z"}}
@pytest.mark.parametrize("key,value",[("workOrderId",True),("date","2026-12-22"),("durationMinutes",30),
    ("timeZone","invalid/zone"),("unavailableReason","forged"),("slots",[])])
def test_independent_payload_rejects_forgery(key,value):
    p=payload();p["data"][key]=value
    with pytest.raises(HTTPException): b.validate_booking_result(p,81,"2026-12-21",20,30)

@pytest.mark.parametrize("key,value",[("operation","WORKORDER_READ"),("organizationId",21),("complexId",31),("resourceId","82")])
def test_meta_scope_rejected(key,value):
    p=payload();p["meta"][key]=value
    with pytest.raises(HTTPException): b.validate_booking_result(p,81,"2026-12-21",20,30)

@pytest.mark.asyncio
@pytest.mark.parametrize("revoke",[False,True])
async def test_tool_live_check_and_marker(monkeypatch,revoke):
    monkeypatch.setattr(b,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,booking_tools_enabled=True,mcp_service_key="a"*48))
    check=AsyncMock(side_effect=[None,HTTPException(403) if revoke else None])
    call=AsyncMock(return_value=payload())
    monkeypatch.setattr(b,"authorize_booking_availability",check)
    monkeypatch.setattr(b,"invoke_tool",call)
    sources=[]
    tool=b.create_booking_tools(user=TECH,complex_id=30,access_token="fixture",sources=sources)[0]
    args={"workOrderId":81,"date":"2026-12-21"}
    if revoke:
        with pytest.raises(HTTPException): await tool.ainvoke(args)
        assert sources==[]
    else:
        assert json.loads(await tool.ainvoke(args))["workOrderId"]==81
        assert sources==[{"kind":"booking_availability_read","work_order_ids":[81]}]
    assert check.await_count==2
    assert call.call_args.kwargs["headers"]["X-Organization-Id"]=="20"

def test_disabled_and_nonstaff(monkeypatch):
    monkeypatch.setattr(b,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,booking_tools_enabled=False))
    assert b.create_booking_tools(user=TECH,complex_id=30,access_token="fixture",sources=[])==[]
