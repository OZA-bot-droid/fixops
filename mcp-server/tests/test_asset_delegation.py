from types import SimpleNamespace

import httpx
import pytest
from pydantic import ValidationError

from app.clients.asset_client import AssetRestClient
from app.core.delegation import DelegatedContext
from app.tools import asset
from app.tools.asset import (
    AssetRestAdapter,
    AssetToolError,
    GetAssetInfoArguments,
    SearchAssetsArguments,
    _execute_asset_tool,
)

CONTEXT=DelegatedContext("fixture",20,30)
def row(**changes):
    return dict(id=1,organizationId=20,complexId=30,locationId=4,categoryId=5,
        categoryName="Pump",assetCode="A1",name="Pump",description="fixture",
        status="ACTIVE",createdAt="2026-12-09T00:00:00Z",updatedAt="2026-12-09T00:00:00Z") | changes

def adapter(rows,status=200,requests=None):
    def handle(request):
        if requests is not None: requests.append(request)
        return httpx.Response(status,json=rows,headers={"Location":"/fallback"})
    return AssetRestAdapter(client=AssetRestClient("http://asset",transport=httpx.MockTransport(handle)))

@pytest.mark.asyncio
async def test_exact_scope_and_projection():
    requests=[]
    result=await adapter([row(secret="not allowed")],requests=requests).get_asset_info(GetAssetInfoArguments(assetId=1),CONTEXT)
    assert result["data"]["id"]==1
    assert "secret" not in result["data"]
    assert len(requests)==1
    assert requests[0].url.path=="/api/assets"
    assert dict(requests[0].url.params)=={"organizationId":"20","complexId":"30"}
    assert requests[0].headers["Authorization"]=="Bearer fixture"
    assert "x-fixops-mcp-key" not in requests[0].headers

@pytest.mark.parametrize("changes",[{"organizationId":21},{"complexId":31},{"complexId":None},{"id":True},{"locationId":0},{"status":"UNKNOWN"},{"createdAt":"invalid"}])
@pytest.mark.asyncio
async def test_invalid_scope_or_row_is_denied(changes):
    with pytest.raises(AssetToolError,match="^DEPENDENCY_UNAVAILABLE$"):
        await adapter([row(),row(**changes)]).search_assets(SearchAssetsArguments(query="Pump"),CONTEXT)

@pytest.mark.parametrize("status",[201,301,302,307,308,500,503])
@pytest.mark.asyncio
async def test_non_200_never_used(status, monkeypatch):
    requests = []
    key = "k" * 48
    monkeypatch.setattr(asset, "get_settings", lambda: SimpleNamespace(mcp_service_key=key))
    ctx = SimpleNamespace(headers={
        "authorization": "Bearer fixture",
        "x-fixops-mcp-key": key,
        "x-organization-id": "20",
        "x-complex-id": "30",
    })
    result = await _execute_asset_tool(
        tool_name="get_asset_info",
        ctx=ctx,
        handler=adapter([row()], status, requests).get_asset_info,
        arguments=GetAssetInfoArguments(assetId=1),
    )
    assert result["ok"] is False
    assert result["error"]["code"] == "DEPENDENCY_UNAVAILABLE"
    assert result["error"]["retryable"] is (status >= 500)
    assert len(requests) == (2 if status == 503 else 1)
    assert all(request.url.path == "/api/assets" for request in requests)
    assert "data" not in result

@pytest.mark.asyncio
async def test_duplicate_and_missing_asset_denied():
    with pytest.raises(AssetToolError,match="^DEPENDENCY_UNAVAILABLE$"):
        await adapter([row(),row()]).get_asset_info(GetAssetInfoArguments(assetId=1),CONTEXT)
    with pytest.raises(AssetToolError,match="^RESOURCE_NOT_FOUND$"):
        await adapter([row()]).get_asset_info(GetAssetInfoArguments(assetId=2),CONTEXT)

def test_no_scope_override_in_arguments():
    with pytest.raises(ValidationError):
        SearchAssetsArguments(query="Pump",complexId=99)
    with pytest.raises(ValidationError):
        GetAssetInfoArguments(assetId=True)

@pytest.mark.asyncio
async def test_factory_scope_and_limit():
    result=await adapter([row(complexId=None),row(id=2,complexId=None)]).search_assets(
        SearchAssetsArguments(query="Pump",limit=1),DelegatedContext("fixture",20,None))
    assert result["data"]["resourceIds"]==["1"]
    assert result["data"]["visibility"]=="organization"
