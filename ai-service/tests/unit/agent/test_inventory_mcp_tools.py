"""Inventory tools remain hidden unless explicitly enabled for an authorized role."""
from types import SimpleNamespace
from unittest.mock import patch

import pytest
from fastapi import HTTPException

from app.agent.tools.inventory_tools import create_inventory_tools
from app.schemas.auth import VerifiedUserContext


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
