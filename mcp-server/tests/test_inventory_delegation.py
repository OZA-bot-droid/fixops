"""Fail-closed Inventory authentication and REST scope propagation tests."""
from types import SimpleNamespace
from unittest.mock import patch

import httpx

from app.tools import inventory

import pytest

from app.core.config import get_settings


KEY = "k" * 48

@pytest.fixture(autouse=True)
def reset_settings_cache():
    get_settings.cache_clear()

    yield

    get_settings.cache_clear()


import pytest

@pytest.fixture(autouse=True)
def clear_cached_settings():
    inventory.get_settings.cache_clear()
    yield
    inventory.get_settings.cache_clear()


def context(headers):
    return SimpleNamespace(headers=headers)


def headers(*, key=KEY, org="7", complex_id="3", jwt="sample"):
    return {
        "x-fixops-mcp-key": key,
        "authorization": f"Bearer {jwt}",
        "x-organization-id": org,
        "x-complex-id": complex_id,
    }


def test_missing_service_key_never_calls_inventory(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    with patch.object(inventory.httpx, "get") as get:
        result = inventory.get_part_stock(10, ctx=context(headers(key="bad")))
    assert result["ok"] is False
    assert result["error"]["code"] == "UNAUTHENTICATED"
    get.assert_not_called()


def test_scope_does_not_come_from_tool_parameters(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    payload = {
        "success": True, "timestamp": "2026-12-03T00:00:00Z",
        "data": {"content": [{"id": 10, "sku": "A", "name": "Bolt",
                            "quantity": 2, "unit": "EA", "status": "ACTIVE"}],
                 "page": 0, "size": 10, "totalElements": 1},
    }
    def respond(url, *, params, headers, **kwargs):
        assert params["organizationId"] == 7
        assert params["complexId"] == 3
        assert params["q"] == "Bolt"
        assert headers == {"Authorization": "Bearer sample"}
        assert kwargs["follow_redirects"] is False
        return httpx.Response(200, json=payload)
    with patch.object(inventory.httpx, "get", side_effect=respond):
        result = inventory.search_parts("Bolt", ctx=context(headers()))
    assert result["ok"] is True
    assert result["data"]["count"] == 1


def test_invalid_organization_is_denied(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    with patch.object(inventory.httpx, "get") as get:
        result = inventory.search_parts("Bolt", ctx=context(headers(org="-1")))
    assert result["error"]["code"] == "UNAUTHENTICATED"
    get.assert_not_called()


def test_invalid_stock_quantity_fails_closed(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    for quantity in (None, "2", -1, True):
        payload = {"success": True, "data": {
            "id": 10, "sku": "A", "name": "Bolt", "unit": "EA",
            "status": "ACTIVE", "quantity": quantity, "safetyStock": 5,
        }}
        with patch.object(inventory.httpx, "get", return_value=httpx.Response(200, json=payload)):
            result = inventory.get_part_stock(10, ctx=context(headers()))
        assert result["ok"] is False
        assert result["error"]["code"] == "DEPENDENCY_UNAVAILABLE"


def test_empty_page_is_valid(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    payload = {"success": True, "data": {
        "content": [], "page": 0, "size": 10, "totalElements": 0,
    }}
    with patch.object(inventory.httpx, "get", return_value=httpx.Response(200, json=payload)):
        result = inventory.search_parts("Bolt", ctx=context(headers()))
    assert result["data"] == {"items": [], "count": 0, "truncated": False}


def test_unicode_service_key_is_denied(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    with patch.object(inventory.httpx, "get") as get:
        result = inventory.search_parts("Bolt", ctx=context(headers(key="한글")))
    assert result["error"]["code"] == "UNAUTHENTICATED"
    get.assert_not_called()


def test_downstream_authorization_denial_is_not_bypassed(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    with patch.object(inventory.httpx, "get", return_value=httpx.Response(403, json={})) as get:
        result = inventory.search_parts("Bolt", ctx=context(headers()))
    assert result["error"]["code"] == "ORG_ACCESS_DENIED"
    get.assert_called_once()


@pytest.mark.parametrize("changes", [
    {"authorization": "Bearer sample token"},
    {"authorization": "Bearer sample\r\n"},
    {"x-organization-id": "1_000"},
    {"x-organization-id": "9223372036854775808"},
    {"x-complex-id": "0"},
    {"x-complex-id": " "},
    {"Authorization": "Bearer conflicting"},
])
def test_common_delegation_rejects_ambiguous_input(monkeypatch, changes):
    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)
    with patch.object(inventory.httpx, "get") as get:
        result = inventory.search_parts("Bolt", ctx=context(headers() | changes))
    assert result["error"]["code"] == "UNAUTHENTICATED"
    get.assert_not_called()

def test_common_delegation_is_immutable_and_excludes_service_key():
    from dataclasses import FrozenInstanceError
    from app.core.delegation import parse_delegation
    delegated = parse_delegation(headers(complex_id=""), KEY)
    assert delegated.scope_params() == {"organizationId": 7}
    assert delegated.authorization_headers() == {"Authorization": "Bearer sample"}
    assert "sample" not in repr(delegated)
    with pytest.raises(FrozenInstanceError):
        delegated.organization_id = 8


@pytest.mark.parametrize("status", [301,302,307,308,500,503])
def test_non_success_body_never_authorizes(monkeypatch,status):
    monkeypatch.setenv("MCP_SERVICE_KEY",KEY)
    payload={"success":True,"data":{"content":[],"page":0,"size":10,"totalElements":0}}
    with patch.object(inventory.httpx,"get",return_value=httpx.Response(status,json=payload)) as get:
        result=inventory.search_parts("Bolt",ctx=context(headers()))
    assert result["error"]["code"]=="DEPENDENCY_UNAVAILABLE"
    assert get.call_count==1
    assert get.call_args.kwargs["follow_redirects"] is False

def test_scope_override_never_reaches_downstream(monkeypatch):
    monkeypatch.setenv("MCP_SERVICE_KEY",KEY)
    with patch.object(inventory.httpx,"get") as get:
        result=inventory._call("search_parts","/inventory/parts",{"complexId":99},ctx=context(headers(complex_id="")),response_model=inventory.PartPageResponse)
    assert result["error"]["code"]=="INVALID_INPUT"
    get.assert_not_called()

@pytest.mark.parametrize("changes", [{"status":"INACTIVE"},{"quantity":5}])
def test_invalid_low_stock_result(monkeypatch,changes):
    monkeypatch.setenv("MCP_SERVICE_KEY",KEY)
    row={"id":1,"sku":"A","name":"Bolt","quantity":2,"unit":"EA","safetyStock":5,"status":"ACTIVE"} | changes
    payload={"success":True,"data":{"content":[row],"page":0,"size":10,"totalElements":1}}
    with patch.object(inventory.httpx,"get",return_value=httpx.Response(200,json=payload)):
        result=inventory.get_low_stock_parts(ctx=context(headers()))
    assert result["error"]["code"]=="DEPENDENCY_UNAVAILABLE"
