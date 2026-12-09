import json
import pytest
from types import SimpleNamespace
from unittest.mock import AsyncMock
from fastapi import HTTPException
from app.agent.tools import asset_tools as a
from app.schemas.auth import VerifiedUserContext

USER=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")
def payload(**changes):
    row=dict(id=4,organizationId=2,complexId=3,locationId=5,categoryId=6,status="ACTIVE",
        name="Pump",assetCode="P1",categoryName="Pump",createdAt="2026-12-09T00:00:00Z",updatedAt="2026-12-09T00:00:00Z") | changes
    return {"ok":True,"data":row,"meta":{"sourceService":"asset","visibility":"complex","checkedAt":"2026-12-09T00:00:00Z","resourceId":"4"}}

@pytest.mark.parametrize("changes",[{"id":5},{"organizationId":9},{"complexId":9},{"complexId":True},{"status":"UNKNOWN"},{"createdAt":"invalid"}])
def test_invalid_result(changes):
    with pytest.raises(HTTPException) as exc:
        a.validate_asset_result("get_asset_info",{"assetId":4},payload(**changes),2,3)
    assert exc.value.status_code==503

@pytest.mark.asyncio
@pytest.mark.parametrize("revoked",[False,True])
async def test_asset_tool_rechecks_and_records_dependency(monkeypatch,revoked):
    monkeypatch.setattr(a,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,mcp_service_key="x"*43))
    check=AsyncMock(side_effect=[None,HTTPException(status_code=403)] if revoked else [None,None])
    invoke=AsyncMock(return_value=payload(secret="hidden"))
    monkeypatch.setattr(a,"authorize_asset_read",check)
    monkeypatch.setattr(a,"invoke_tool",invoke)
    sources=[]
    tool=a.create_asset_tools(user=USER,complex_id=3,access_token="fixture",sources=sources)[0]
    if revoked:
        with pytest.raises(HTTPException): await tool.ainvoke({"assetId":4})
        assert sources==[]
    else:
        result=json.loads(await tool.ainvoke({"assetId":4}))
        assert "secret" not in result["data"]
        assert sources==[{"kind":"asset_read"}]
    assert check.await_count==2
    assert invoke.await_args.kwargs["headers"]["X-Complex-Id"]=="3"
