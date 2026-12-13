import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from app.agent.tools import asset_tools as a
from app.integrations.asset_response import validate_asset_response
from app.schemas.auth import VerifiedUserContext

USER=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")
def payload(**changes):
    row = {
        "id": 4, "organizationId": 2, "complexId": 3, "locationId": 5, "categoryId": 6,
        "status": "ACTIVE", "name": "Pump", "assetCode": "P1", "categoryName": "Pump",
        "description": None, "truncated": False,
        "createdAt": "2026-12-09T00:00:00Z", "updatedAt": "2026-12-09T00:00:00Z",
        "sourceService": "asset", "visibility": "complex",
        "checkedAt": "2026-12-09T00:00:00Z", "resourceId": "asset:4",
    } | changes
    return {"ok": True, "data": row, "toolName": "get_asset_info", "traceId": "fixture"}

@pytest.mark.parametrize("changes",[{"id":5},{"organizationId":9},{"complexId":9},{"complexId":True},{"status":"UNKNOWN"},{"createdAt":"invalid"}])
def test_invalid_result(changes):
    with pytest.raises(ValueError):
        validate_asset_response(
            "get_asset_info", {"assetId": 4}, payload(**changes),
            organization_id=2, complex_id=3,
        )

@pytest.mark.asyncio
@pytest.mark.parametrize("revoked",[False,True])
async def test_asset_tool_rechecks_and_records_dependency(monkeypatch,revoked):
    monkeypatch.setattr(a,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,mcp_service_key="x"*43))
    check=AsyncMock(side_effect=[None,HTTPException(status_code=403)] if revoked else [None,None])
    # invoke_tool은 검증 및 필드 투영을 완료한 응답을 반환
    projected = validate_asset_response(
        "get_asset_info", {"assetId": 4}, payload(secret="hidden"),
        organization_id=2, complex_id=3,
    )
    assert "secret" not in projected["data"]
    invoke=AsyncMock(return_value=projected)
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
        assert len(sources) == 2
        assert sources[1] == {"kind": "asset_read"}
        assert sources[0]["kind"] == "mcp"
        assert sources[0]["source_service"] == "asset"
        assert sources[0]["resource_id"] == "asset:4"
        assert sources[0]["tool_name"] == "get_asset_info"
        assert sources[0]["visibility"] == "complex"
    assert check.await_count==2
    assert invoke.await_args.kwargs["headers"]["X-Complex-Id"]=="3"
