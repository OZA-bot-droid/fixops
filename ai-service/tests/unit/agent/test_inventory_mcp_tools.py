"""Inventory tools remain hidden unless explicitly enabled for an authorized role."""
from types import SimpleNamespace
from unittest.mock import patch

import pytest
from fastapi import HTTPException

from app.agent.tools.inventory_tools import create_inventory_tools
from app.schemas.auth import VerifiedUserContext
from app.integrations.inventory_response import validate_inventory_response


def make_user(role):
    return VerifiedUserContext(member_id=1, organization_id=2, role=role)


def settings(enabled, key="a" * 48):
    return SimpleNamespace(mcp_tools_enabled=enabled, mcp_service_key=key)


def test_tools_disabled_by_default():
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(False)):
        assert create_inventory_tools(
            user=make_user("ADMIN"), complex_id=None, access_token="secret",
        ) == []


def test_user_cannot_use_inventory_tools():
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(True)):
        assert create_inventory_tools(
            user=make_user("USER"), complex_id=None, access_token="secret",
        ) == []


def test_enabled_tools_only_expose_business_arguments():
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(True)):
        tools = create_inventory_tools(
            user=make_user("TECHNICIAN"), complex_id=3, access_token="secret",
        )
    assert {item.name for item in tools} == {
        "get_part_stock", "get_low_stock_parts", "search_parts",
    }
    for item in tools:
        fields = item.args_schema.model_fields
        assert "access_token" not in fields
        assert "organization_id" not in fields
        assert "complex_id" not in fields
        assert "headers" not in fields


def test_no_service_key_fails_closed():
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(True, "")):
        with pytest.raises(HTTPException) as exc:
            create_inventory_tools(
                user=make_user("ADMIN"), complex_id=None, access_token="secret",
            )

    assert exc.value.status_code == 503


@pytest.mark.asyncio
async def test_inventory_tool_invokes_mcp_once():
    from unittest.mock import AsyncMock
    payload = {
        "ok": True, "toolName": "search_parts", "traceId": "fixture",
        "data": {
            "items": [], "count": 0, "truncated": False,
            "sourceService": "inventory", "resourceId": "part:list",
            "checkedAt": "2026-12-09T00:00:00Z", "visibility": "organization",
        },
    }
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(True)), \
         patch("app.agent.tools.inventory_tools.authorize_inventory_read", new_callable=AsyncMock), \
         patch("app.agent.tools.inventory_tools.invoke_tool", new_callable=AsyncMock) as invoke:
        invoke.return_value = payload
        tools = create_inventory_tools(user=make_user("ADMIN"), complex_id=3, access_token="secret")
        search = next(t for t in tools if t.name == "search_parts")
        await search.ainvoke({"query": "Bolt", "limit": 10})
        invoke.assert_awaited_once()
        assert invoke.call_args.kwargs["headers"]["X-Organization-Id"] == "2"


def test_household_has_no_inventory_tools():
    user = VerifiedUserContext(member_id=1, organization_id=2, role="USER",
                               account_type="HOUSEHOLD", occupancy_version=2)
    with patch("app.agent.tools.inventory_tools.get_settings", return_value=settings(True)):
        assert create_inventory_tools(user=user, complex_id=3, access_token="secret") == []


@pytest.mark.parametrize("changes", [{"partId":9},{"quantity":True},{"quantity":-1},{"belowSafetyStock":False}])
def test_invalid_detail_rejected(changes):
    data = {
        "partId": 1, "sku": "A", "name": "Bolt", "quantity": 2,
        "unit": "EA", "safetyStock": 3, "status": "ACTIVE",
        "belowSafetyStock": True, "sourceService": "inventory",
        "resourceId": "part:1", "checkedAt": "2026-12-09T00:00:00Z",
        "visibility": "organization",
    }
    payload = {
        "ok": True, "data": data | changes,
        "toolName": "get_part_stock", "traceId": "fixture",
    }
    with pytest.raises(ValueError):
        validate_inventory_response("get_part_stock", {"partId": 1}, payload)


def test_response_projection_excludes_unapproved_fields():
    row = {
        "partId": 1, "sku": "A", "name": "Bolt", "quantity": 2,
        "unit": "EA", "status": "ACTIVE", "secret": "fixture",
    }
    payload = {
        "ok": True, "toolName": "search_parts", "traceId": "fixture",
        "data": {
            "items": [row], "count": 1, "truncated": False,
            "sourceService": "inventory", "resourceId": "part:list",
            "checkedAt": "2026-12-09T00:00:00Z",
            "visibility": "organization", "secret": "fixture",
        },
    }
    result = validate_inventory_response("search_parts", {"limit": 1}, payload)
    assert "secret" not in result["data"]["items"][0]
    assert "secret" not in result["data"]
