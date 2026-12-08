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
