import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from app.agent.tools import booking_tools
from app.conversations.access import (
    WorkOrderAccess,
    collect_workorder_dependencies,
    inherited_access_dependencies,
    message_is_accessible,
)
from app.schemas.auth import VerifiedUserContext


def make_tools(monkeypatch, role="ADMIN", mcp_enabled=True, booking_enabled=True):
    monkeypatch.setattr(booking_tools, "get_settings", lambda: SimpleNamespace(
        mcp_tools_enabled=mcp_enabled,
        booking_tools_enabled=booking_enabled,
        mcp_service_key="k" * 43,
    ))
    authorize = AsyncMock()
    invoke = AsyncMock()
    monkeypatch.setattr(booking_tools, "require_workorder_sources", authorize)
    monkeypatch.setattr(booking_tools, "invoke_tool", invoke)
    sources = []
    tools = booking_tools.create_booking_tools(
        user=VerifiedUserContext(member_id=1, organization_id=2, role=role),
        complex_id=3, access_token="test-token", sources=sources,
    )
    return tools, authorize, invoke, sources


@pytest.mark.parametrize("role,mcp_enabled,booking_enabled,allowed", [
    ("ADMIN", True, True, True),
    ("TECHNICIAN", True, True, True),
    ("USER", True, True, False),
    ("ADMIN", False, True, False),
    ("ADMIN", True, False, False),
])
def test_booking_catalog(monkeypatch, role, mcp_enabled, booking_enabled, allowed):
    tools, _, _, _ = make_tools(monkeypatch, role, mcp_enabled, booking_enabled)
    assert [t.name for t in tools] == (["get_available_slots"] if allowed else [])


@pytest.mark.asyncio
async def test_booking_cache_requires_current_booking_permission(monkeypatch):
    tools, authorize, invoke, sources = make_tools(monkeypatch)
    invoke.return_value = {
        "ok": True, "toolName": "get_available_slots", "traceId": "test",
        "data": {"sourceService": "workorder", "resourceId": "workorder:42",
                 "checkedAt": "2026-12-13T00:00:00Z", "visibility": "complex",
                 "workOrderId": 42, "date": "2026-12-14", "slots": []},
    }
    args = {"workOrderId": 42, "date": "2026-12-14"}
    marker = {"kind": "booking_availability_read", "work_order_ids": [42]}
    result = await tools[0].ainvoke(args)
    assert json.loads(result)["ok"]
    assert authorize.await_count == 2
    assert all(call.args[-1] == [marker] for call in authorize.await_args_list)
    assert marker in sources
    assert collect_workorder_dependencies(sources).booking_batches == ((42,),)
    assert not collect_workorder_dependencies(sources).batches
    authorize.side_effect = HTTPException(403, "denied")
    with pytest.raises(HTTPException):
        await tools[0].ainvoke(args)
    invoke.assert_awaited_once()


@pytest.mark.asyncio
async def test_booking_denied_before_mcp(monkeypatch):
    tools, authorize, invoke, sources = make_tools(monkeypatch)
    authorize.side_effect = HTTPException(403, "denied")
    with pytest.raises(HTTPException):
        await tools[0].ainvoke({"workOrderId": 42, "date": "2026-12-14"})
    invoke.assert_not_awaited()
    assert not sources


def test_booking_source_requires_booking_not_workorder_read():
    source = {"kind": "mcp", "source_service": "workorder",
              "resource_id": "workorder:42", "tool_name": "get_available_slots",
              "visibility": "complex", "checked_at": "2026-12-13T00:00:00Z"}
    message = {"role": "assistant", "sources": [source]}
    read = WorkOrderAccess(item_ids=frozenset({42}))
    booking = WorkOrderAccess(booking_ids=frozenset({42}))
    assert not message_is_accessible(message, set(), workorder_access=read)
    assert message_is_accessible(message, set(), workorder_access=booking)
    assert inherited_access_dependencies([source]) == [
        {"kind": "booking_availability_read", "work_order_ids": [42]},
    ]
