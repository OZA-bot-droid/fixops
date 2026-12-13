import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from app.agent.tools import workorder_tools
from app.conversations.access import (
    WorkOrderAccess,
    collect_workorder_dependencies,
    message_is_accessible,
    workorder_sources_accessible,
)
from app.schemas.auth import VerifiedUserContext
from app.schemas.mcp_source import McpSource


def make_tools(monkeypatch, role="ADMIN", enabled=True):
    monkeypatch.setattr(workorder_tools, "get_settings", lambda: SimpleNamespace(
        mcp_tools_enabled=enabled, mcp_service_key="k" * 43,
    ))
    authorize = AsyncMock()
    invoke = AsyncMock()
    monkeypatch.setattr(workorder_tools, "require_workorder_sources", authorize)
    monkeypatch.setattr(workorder_tools, "invoke_tool", invoke)
    sources = []
    tools = workorder_tools.create_workorder_tools(
        user=VerifiedUserContext(member_id=1, organization_id=2, role=role),
        complex_id=3, access_token="test-token", sources=sources,
    )
    return {t.name: t for t in tools}, authorize, invoke, sources


@pytest.mark.parametrize("role,names", [
    ("ADMIN", {"get_work_order", "search_work_orders"}),
    ("TECHNICIAN", {"get_work_order", "get_my_work_orders"}),
    ("USER", set()),
])
def test_role_catalog(monkeypatch, role, names):
    tools, _, _, _ = make_tools(monkeypatch, role)
    assert set(tools) == names


def test_disabled_catalog(monkeypatch):
    tools, _, _, _ = make_tools(monkeypatch, enabled=False)
    assert not tools


def list_payload(ids):
    return {"ok": True, "toolName": "search_work_orders", "traceId": "test",
            "data": {"sourceService": "workorder", "resourceId": "workorder:list",
                     "resourceIds": [str(i) for i in ids],
                     "checkedAt": "2026-12-13T00:00:00Z", "visibility": "complex",
                     "count": len(ids), "items": [{"id": i} for i in ids]}}


@pytest.mark.asyncio
async def test_list_cache_rechecks_returned_ids(monkeypatch):
    tools, authorize, invoke, sources = make_tools(monkeypatch)
    invoke.return_value = list_payload([42, 43])
    result = await tools["search_work_orders"].ainvoke({})
    assert json.loads(result)["ok"]
    assert authorize.await_args_list[0].args[-1] == [{"kind": "workorder_read"}]
    assert authorize.await_args_list[1].args[-1] == [
        {"kind": "workorder_read"},
        {"kind": "workorder_item_read", "work_order_ids": [42, 43]},
    ]
    assert collect_workorder_dependencies(sources).batches == ((42, 43),)
    # A cache hit cannot bypass current resource authorization.
    authorize.side_effect = [None, HTTPException(403, "denied")]
    with pytest.raises(HTTPException) as exc:
        await tools["search_work_orders"].ainvoke({})
    assert exc.value.status_code == 403
    invoke.assert_awaited_once()


@pytest.mark.asyncio
async def test_empty_list_preserves_list_permission(monkeypatch):
    tools, authorize, invoke, sources = make_tools(monkeypatch)
    invoke.return_value = list_payload([])
    await tools["search_work_orders"].ainvoke({})
    assert all(call.args[-1] == [{"kind": "workorder_read"}]
               for call in authorize.await_args_list)
    assert collect_workorder_dependencies(sources).admin_read
    assert not collect_workorder_dependencies(sources).batches


@pytest.mark.asyncio
async def test_denied_detail_never_calls_mcp(monkeypatch):
    tools, authorize, invoke, sources = make_tools(monkeypatch, "TECHNICIAN")
    authorize.side_effect = HTTPException(403, "denied")
    with pytest.raises(HTTPException):
        await tools["get_work_order"].ainvoke({"workOrderId": 42})
    assert authorize.await_args.args[-1] == [
        {"kind": "workorder_item_read", "work_order_ids": [42]},
    ]
    invoke.assert_not_awaited()
    assert not sources


def test_public_list_source_requires_all_ids():
    source = {"kind": "mcp", "source_service": "workorder",
              "resource_id": "workorder:list", "resource_ids": [42, 43],
              "tool_name": "search_work_orders", "visibility": "complex",
              "checked_at": "2026-12-13T00:00:00Z"}
    message = {"role": "assistant", "sources": [source]}
    partial = WorkOrderAccess(admin_read=True, item_ids=frozenset({42}))
    complete = WorkOrderAccess(admin_read=True, item_ids=frozenset({42, 43}))
    assert not message_is_accessible(message, set(), workorder_access=partial)
    assert message_is_accessible(message, set(), workorder_access=complete)
    assert not workorder_sources_accessible([source], None)
    source.pop("resource_ids")
    assert not message_is_accessible(message, set(), workorder_access=complete)
    assert not workorder_sources_accessible([source], complete)


def test_existing_source_shape_unchanged():
    source = {"kind": "mcp", "source_service": "inventory",
              "resource_id": "part:list", "tool_name": "search_parts",
              "visibility": "organization", "checked_at": "2026-12-13T00:00:00Z"}
    assert McpSource.model_validate(source).model_dump(mode="json") == source
    with pytest.raises(ValidationError):
        McpSource.model_validate({**source, "resource_ids": [42]})
