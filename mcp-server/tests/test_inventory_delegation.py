"""Fail-closed async Inventory delegation; no real network or external services."""
from contextlib import asynccontextmanager
from dataclasses import FrozenInstanceError
from types import SimpleNamespace

import httpx
import pytest

from app.clients.http_client import create_http_client
from app.core.config import get_settings
from app.core.delegation import parse_delegation
from app.tools import inventory

KEY = "k" * 48

@pytest.fixture(autouse=True)
def reset_settings_cache(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


def context(headers):
    return SimpleNamespace(headers=headers)


def headers(*, key=KEY, org="7", complex_id="3", jwt="sample"):
    return {"x-fixops-mcp-key": key, "authorization": f"Bearer {jwt}",
            "x-organization-id": org, "x-complex-id": complex_id}


def mock_http(monkeypatch, payload=None, status=200, check=None):
    requests = []
    def handler(request):
        requests.append(request)
        if check: check(request)
        return httpx.Response(status, json=payload if payload is not None else {},
                              headers={"Location": "http://inventory.invalid/redirect"})
    @asynccontextmanager
    async def client_for_context(ctx):
        # Use the production client factory (redirects/cookies/trust_env settings).
        async with create_http_client("http://inventory.invalid", transport=httpx.MockTransport(handler)) as client:
            assert client.follow_redirects is False
            yield client
    monkeypatch.setattr(inventory, "inventory_client_for_context", client_for_context)
    return requests


def page(rows):
    return {"success":True,"timestamp":"2026-12-03T00:00:00Z",
            "data":{"content":rows,"page":0,"size":10,"totalElements":len(rows)}}


def row(**changes):
    return dict(id=10,sku="A",name="Bolt",quantity=2,unit="EA",status="ACTIVE",safetyStock=5) | changes

@pytest.mark.asyncio
async def test_missing_service_key_never_calls_inventory(monkeypatch):
    requests=mock_http(monkeypatch)
    result=await inventory.get_part_stock(10,ctx=context(headers(key="bad")))
    assert result["ok"] is False and result["error"]["code"]=="UNAUTHENTICATED"
    assert requests==[]

@pytest.mark.asyncio
async def test_scope_does_not_come_from_tool_parameters(monkeypatch):
    def check(request):
        assert dict(request.url.params)=={"organizationId":"7","complexId":"3","q":"Bolt","size":"10","status":"ACTIVE"}
        assert request.headers["Authorization"]=="Bearer sample"
        assert "x-fixops-mcp-key" not in request.headers
    requests=mock_http(monkeypatch,page([row()]),check=check)
    result=await inventory.search_parts("Bolt",ctx=context(headers()))
    assert result["ok"] is True and result["data"]["count"]==1 and len(requests)==1

@pytest.mark.asyncio
async def test_invalid_organization_is_denied(monkeypatch):
    requests=mock_http(monkeypatch)
    result=await inventory.search_parts("Bolt",ctx=context(headers(org="-1")))
    assert result["error"]["code"]=="UNAUTHENTICATED" and not requests

@pytest.mark.asyncio
async def test_invalid_stock_quantity_fails_closed(monkeypatch):
    for quantity in (None,"2",-1,True):
        mock_http(monkeypatch,{"success":True,"data":row(quantity=quantity)})
        result=await inventory.get_part_stock(10,ctx=context(headers()))
        assert result["ok"] is False and result["error"]["code"]=="DEPENDENCY_UNAVAILABLE"

@pytest.mark.asyncio
async def test_empty_page_is_valid(monkeypatch):
    mock_http(monkeypatch,page([]))
    result=await inventory.search_parts("Bolt",ctx=context(headers()))
    assert result["ok"] is True
    data=result["data"]
    assert {k:data[k] for k in ("items","count","truncated")}=={"items":[],"count":0,"truncated":False}
    assert data["sourceService"]=="inventory" and data["resourceId"]=="part:list"
    assert data["visibility"]=="organization" and data["checkedAt"]=="2026-12-03T00:00:00Z"

@pytest.mark.asyncio
async def test_unicode_service_key_is_denied(monkeypatch):
    requests=mock_http(monkeypatch)
    result=await inventory.search_parts("Bolt",ctx=context(headers(key="한글")))
    assert result["error"]["code"]=="UNAUTHENTICATED" and not requests

@pytest.mark.asyncio
async def test_downstream_authorization_denial_is_not_bypassed(monkeypatch):
    requests=mock_http(monkeypatch,status=403)
    result=await inventory.search_parts("Bolt",ctx=context(headers()))
    assert result["error"]["code"]=="ORG_ACCESS_DENIED" and len(requests)==1

@pytest.mark.parametrize("changes",[
    {"authorization":"Bearer sample token"},{"authorization":"Bearer sample\r\n"},
    {"x-organization-id":"1_000"},{"x-organization-id":"9223372036854775808"},
    {"x-complex-id":"0"},{"x-complex-id":" "},{"Authorization":"Bearer conflicting"},
])
@pytest.mark.asyncio
async def test_common_delegation_rejects_ambiguous_input(monkeypatch,changes):
    requests=mock_http(monkeypatch)
    result=await inventory.search_parts("Bolt",ctx=context(headers() | changes))
    assert result["error"]["code"]=="UNAUTHENTICATED" and not requests


def test_common_delegation_is_immutable_and_excludes_service_key():
    delegated=parse_delegation(headers(complex_id=""),KEY)
    assert delegated.scope_params()=={"organizationId":7}
    assert delegated.authorization_headers()=={"Authorization":"Bearer sample"}
    assert "sample" not in repr(delegated)
    with pytest.raises(FrozenInstanceError): delegated.organization_id=8

@pytest.mark.parametrize("status",[301,302,307,308,500,503])
@pytest.mark.asyncio
async def test_non_success_body_never_authorizes(monkeypatch,status):
    requests=mock_http(monkeypatch,page([]),status=status)
    result=await inventory.search_parts("Bolt",ctx=context(headers()))
    assert result["error"]["code"]=="DEPENDENCY_UNAVAILABLE"
    assert len(requests)==(2 if status==503 else 1)
    assert all(r.url.path=="/inventory/parts" for r in requests)

@pytest.mark.asyncio
async def test_scope_override_never_reaches_downstream(monkeypatch):
    requests=mock_http(monkeypatch)
    result=await inventory._call("search_parts","/inventory/parts",{"complexId":99},ctx=context(headers(complex_id="")),response_model=inventory.PartPageResponse)
    assert result["error"]["code"]=="INVALID_INPUT" and not requests

@pytest.mark.parametrize("changes",[{"status":"INACTIVE"},{"quantity":5}])
@pytest.mark.asyncio
async def test_invalid_low_stock_result(monkeypatch,changes):
    mock_http(monkeypatch,page([row(**changes)]))
    result=await inventory.get_low_stock_parts(ctx=context(headers()))
    assert result["error"]["code"]=="DEPENDENCY_UNAVAILABLE"
