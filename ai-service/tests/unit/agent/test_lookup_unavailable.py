import pytest
from fastapi import HTTPException
from unittest.mock import AsyncMock

from app.agent.tools.mcp_tool_executor import McpToolExecutor
from app.core.exceptions import LookupUnavailable


def make_executor(name, service, *, check=None, payload=None):
    check = check if check is not None else AsyncMock()
    invoke = AsyncMock(return_value=payload)
    sources = []
    executor = McpToolExecutor(
        source_service=service, allowed_tools=frozenset({name}),
        headers={}, invoke_tool=invoke, sources=sources,
        authorize_dependencies=check if service == "workorder" else None,
        authorize_read=check if service != "workorder" else None,
    )
    return executor, check, invoke, sources


@pytest.mark.asyncio
@pytest.mark.parametrize("name,args", [
    ("get_work_order", {"workOrderId": 3}),
    ("get_available_slots", {"workOrderId": 3, "date": "2026-12-14"}),
])
async def test_initial_resource_denial_is_safe_and_never_calls_mcp(name, args):
    executor, check, invoke, sources = make_executor(
        name, "workorder", check=AsyncMock(side_effect=HTTPException(403)),
    )
    with pytest.raises(LookupUnavailable) as exc:
        await executor.invoke(name, args)
    assert exc.value.status_code == 403
    assert exc.value.tool_name == name
    check.assert_awaited_once()
    invoke.assert_not_awaited()
    assert not sources and not executor.successful_results


@pytest.mark.asyncio
@pytest.mark.parametrize("service,name,args", [
    ("asset", "get_asset_info", {"assetId": 3}),
    ("inventory", "get_part_stock", {"partId": 3}),
    ("workorder", "get_work_order", {"workOrderId": 3}),
    ("workorder", "get_available_slots", {"workOrderId": 3, "date": "2026-12-14"}),
])
@pytest.mark.parametrize("code,status", [
    ("RESOURCE_NOT_FOUND", 404), ("INVALID_INPUT", 422),
])
async def test_known_mcp_failure_has_no_success_source(service, name, args, code, status):
    payload = {
        "ok": False, "toolName": name, "traceId": "test",
        "error": {"code": code, "retryable": False},
    }
    executor, check, invoke, sources = make_executor(name, service, payload=payload)
    with pytest.raises(LookupUnavailable) as exc:
        await executor.invoke(name, args)
    assert exc.value.status_code == status
    assert exc.value.tool_name == name
    check.assert_awaited_once()
    invoke.assert_awaited_once()
    assert not sources and not executor.successful_results


@pytest.mark.asyncio
@pytest.mark.parametrize("code,status", [
    ("UNAUTHENTICATED", 403), ("ORG_ACCESS_DENIED", 403),
    ("SESSION_NOT_ACTIVE", 403), ("DEPENDENCY_UNAVAILABLE", 503),
    ("DEPENDENCY_TIMEOUT", 504), ("RATE_LIMITED", 429),
])
async def test_mcp_security_and_dependency_errors_remain_errors(code, status):
    name = "get_available_slots"
    executor, _, _, sources = make_executor(name, "workorder", payload={
        "ok": False, "error": {"code": code},
    })
    with pytest.raises(HTTPException) as exc:
        await executor.invoke(name, {"workOrderId": 3, "date": "2026-12-14"})
    assert exc.value.status_code == status
    assert not isinstance(exc.value, LookupUnavailable)
    assert not sources


@pytest.mark.asyncio
@pytest.mark.parametrize("service,name,args", [
    ("asset", "get_asset_info", {"assetId": 3}),
    ("inventory", "get_part_stock", {"partId": 3}),
    ("workorder", "search_work_orders", {}),
])
async def test_scope_denial_remains_error(service, name, args):
    executor, _, invoke, _ = make_executor(
        name, service, check=AsyncMock(side_effect=HTTPException(403)),
    )
    with pytest.raises(HTTPException) as exc:
        await executor.invoke(name, args)
    assert not isinstance(exc.value, LookupUnavailable)
    invoke.assert_not_awaited()


@pytest.mark.asyncio
async def test_post_lookup_revocation_remains_error():
    name = "get_work_order"
    executor, _, _, sources = make_executor(
        name, "workorder",
        check=AsyncMock(side_effect=[None, HTTPException(403)]),
        payload={"ok": True, "data": {}},
    )
    with pytest.raises(HTTPException) as exc:
        await executor.invoke(name, {"workOrderId": 3})
    assert not isinstance(exc.value, LookupUnavailable)
    assert not sources and not executor.successful_results
