from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi import HTTPException
from fastapi.security import HTTPAuthorizationCredentials

from app.agent.tools import inventory_tools
from app.api.dependencies import authentication, authorization
from app.schemas.auth import VerifiedUserContext


@pytest.mark.asyncio
@pytest.mark.parametrize("name,args", [
    ("get_part_stock", {"partId": 1}),
    ("get_low_stock_parts", {"limit": 2}),
    ("search_parts", {"query": "pump", "limit": 2}),
])
async def test_inventory_calls_once(monkeypatch, name, args):
    monkeypatch.setattr(inventory_tools, "get_settings", lambda: SimpleNamespace(
        mcp_tools_enabled=True, mcp_service_key="x" * 43))
    check = AsyncMock()
    monkeypatch.setattr(inventory_tools, "authorize_inventory_read", check)
    invoke = AsyncMock(return_value={"ok": True, "data": {}})
    monkeypatch.setattr(inventory_tools, "invoke_tool", invoke)
    user = VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN")
    tools = inventory_tools.create_inventory_tools(
        user=user, complex_id=1, access_token="test")
    await next(t for t in tools if t.name == name).ainvoke(args)
    assert check.await_count == 2
    invoke.assert_awaited_once_with(name, args, headers={
        "Authorization": "Bearer test", "X-FixOps-MCP-Key": "x" * 43,
        "X-Organization-Id": "1", "X-Complex-Id": "1",
    })


@pytest.mark.parametrize("role", [[], {}])
def test_unhashable_role_is_denied(monkeypatch, role):
    monkeypatch.setattr(authentication, "verify_access_token", lambda _: {
        "sub": "1", "sid": str(uuid4()), "memberships": [
            {"organizationId": 1, "membershipId": 1, "role": role}
        ]})
    with pytest.raises(HTTPException) as exc:
        authentication.require_verified_user(
            HTTPAuthorizationCredentials(scheme="Bearer", credentials="test"), 1)
    assert exc.value.status_code == 403


@pytest.mark.asyncio
@pytest.mark.parametrize("field,value", [
    ("memberId", True), ("organizationId", 1.0), ("allowed", 1),
    ("role", []),
])
async def test_invalid_authorization_types(monkeypatch, field, value):
    monkeypatch.setattr(authorization, "get_settings", lambda: SimpleNamespace(
        ai_authz_key="x" * 43))
    data = {"allowed": True, "memberId": 1, "organizationId": 1, "role": "ADMIN"}
    data[field] = value
    monkeypatch.setattr(authorization, "_request_member_authorization",
                        AsyncMock(return_value=httpx.Response(200, json={"data": data})))
    with pytest.raises(HTTPException) as exc:
        await authorization.authorize_document_access(
            user=VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN"),
            complex_id=1, access_token="test")
    assert exc.value.status_code == 503
