import json
from types import SimpleNamespace
from unittest.mock import AsyncMock
import httpx
import pytest
from fastapi import HTTPException
from app.api.dependencies import authorization as auth
from app.integrations import workorder_authorization as resource
from app.schemas.auth import VerifiedUserContext

ADMIN=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")
TECH=VerifiedUserContext(member_id=1,organization_id=2,role="TECHNICIAN")

def setup(monkeypatch, status=200, changes=None, *, key="x"*43, complex_id=3, user=TECH):
    requests=[]
    data=dict(allowed=True,memberId=1,organizationId=2,complexId=complex_id,
              role=user.role,workOrderIds=[81,82]) | (changes or {})
    def handle(request):
        requests.append(request)
        return httpx.Response(status,json={"success":True,"data":data},headers={"Location":"/fallback"})
    real=httpx.AsyncClient
    monkeypatch.setattr(resource.httpx,"AsyncClient",lambda **kw: real(transport=httpx.MockTransport(handle),**kw))
    monkeypatch.setattr(resource,"get_settings",lambda:SimpleNamespace(
        ai_workorder_read_key=key,workorder_service_url="http://workorder:8083",workorder_auth_timeout_seconds=5))
    return requests

@pytest.mark.asyncio
@pytest.mark.parametrize("user,complex_id",[(ADMIN,3),(TECH,3),(ADMIN,None)])
async def test_exact_batch_transport(monkeypatch,user,complex_id):
    requests=setup(monkeypatch,user=user,complex_id=complex_id)
    await resource.authorize_workorder_items(user=user,complex_id=complex_id,access_token="fixture",work_order_ids=[81,82])
    assert len(requests)==1
    req=requests[0]
    assert req.method=="POST" and req.url.path=="/internal/work-orders/read-check"
    assert req.headers["Authorization"]=="Bearer fixture"
    assert req.headers["X-FixOps-Service-Key"]=="x"*43
    assert req.headers["X-FixOps-Service"]=="ai"
    assert json.loads(req.content)=={"organizationId":2,"complexId":complex_id,"workOrderIds":[81,82]}

@pytest.mark.asyncio
@pytest.mark.parametrize("changes,expected",[
    ({"allowed":False},403),({"allowed":1},503),({"memberId":9},403),
    ({"organizationId":9},403),({"complexId":9},403),({"role":"ADMIN"},403),
    ({"workOrderIds":[81]},403),({"workOrderIds":[82,81]},403),
    ({"workOrderIds":[81,82,83]},403),({"workOrderIds":[81,81]},403),
    ({"workOrderIds":[True,82]},503),({"memberId":True},503)])
async def test_forged_response_denied(monkeypatch,changes,expected):
    setup(monkeypatch,changes=changes)
    with pytest.raises(HTTPException) as exc:
        await resource.authorize_workorder_items(user=TECH,complex_id=3,access_token="fixture",work_order_ids=[81,82])
    assert exc.value.status_code==expected

@pytest.mark.asyncio
@pytest.mark.parametrize("status,expected",[(401,401),(403,403),(404,403),(201,503),(302,503),(307,503),(429,503),(503,503)])
async def test_no_redirect_or_fallback(monkeypatch,status,expected):
    requests=setup(monkeypatch,status=status)
    with pytest.raises(HTTPException) as exc:
        await resource.authorize_workorder_items(user=TECH,complex_id=3,access_token="fixture",work_order_ids=[81,82])
    assert exc.value.status_code==expected and len(requests)==1

@pytest.mark.asyncio
@pytest.mark.parametrize("ids",[[],[True],[0],[81,81],[2**63],list(range(1,102))])
async def test_invalid_batch_no_network(monkeypatch,ids):
    requests=setup(monkeypatch)
    with pytest.raises(HTTPException) as exc:
        await resource.authorize_workorder_items(user=TECH,complex_id=3,access_token="fixture",work_order_ids=ids)
    assert exc.value.status_code==422 and not requests

@pytest.mark.asyncio
@pytest.mark.parametrize("key",["","short","REPLACE_"+"x"*43])
async def test_invalid_key_fails_closed(monkeypatch,key):
    requests=setup(monkeypatch,key=key)
    with pytest.raises(HTTPException) as exc:
        await resource.authorize_workorder_items(user=TECH,complex_id=3,access_token="fixture",work_order_ids=[81,82])
    assert exc.value.status_code==503 and not requests

@pytest.mark.asyncio
async def test_admin_scope_is_independent(monkeypatch):
    monkeypatch.setattr(auth,"get_settings",lambda:SimpleNamespace(ai_authz_key="a"*43))
    decision={"success":True,"data":{"allowed":True,"memberId":1,"membershipId":4,
        "organizationId":2,"complexId":3,"role":"ADMIN","accountType":"PERSONAL",
        "organizationKind":"BUILDING","adminKind":"OWNER","operation":"WORKORDER_ADMIN_READ"}}
    call=AsyncMock(return_value=httpx.Response(200,json=decision))
    monkeypatch.setattr(auth,"_request_member_authorization",call)
    await auth.authorize_workorder_admin_read(user=ADMIN,complex_id=3,access_token="fixture")
    call.assert_awaited_once_with(access_token="fixture",organization_id=2,complex_id=3,workorder_admin_read=True)
    with pytest.raises(HTTPException) as exc:
        await auth.authorize_workorder_admin_read(user=TECH,complex_id=3,access_token="fixture")
    assert exc.value.status_code==403 and call.await_count==1
    decision["data"]["operation"]="WORKORDER_READ"
    call.return_value=httpx.Response(200,json=decision)
    with pytest.raises(HTTPException) as exc:
        await auth.authorize_workorder_admin_read(user=ADMIN,complex_id=3,access_token="fixture")
    assert exc.value.status_code==403


# Phase 2c-2: private markers and bounded collection.
from app.conversations import access


def item_marker(ids):
    return {"kind": "workorder_item_read", "work_order_ids": ids}


@pytest.mark.parametrize("marker", [
    {}, {"kind": "workorder_read", "work_order_ids": [1]},
    {"kind": "workorder_item_read"}, item_marker([]),
    item_marker([True]), item_marker([1.0]), item_marker(["1"]),
    item_marker([0]), item_marker([-1]), item_marker([2**63]),
    item_marker([1, 1]), item_marker(list(range(1, 102))),
    {"kind": "workorder_item_read", "work_order_ids": [1], "document_id": 1},
    {"kind": "workorder_item_read", "work_order_ids": [1], "organization_id": 2},
])
def test_private_marker_rejects_malformed(marker):
    with pytest.raises(ValueError):
        access.parse_workorder_marker(marker)


def test_private_marker_collection_deduplicates_and_batches():
    deps = access.collect_workorder_dependencies([
        {"kind": "inventory_read"}, item_marker(list(range(1, 101))),
        {"kind": "workorder_read"}, {"kind": "asset_read"},
        item_marker(list(range(51, 151))), item_marker([2**63 - 1]),
    ])
    assert deps.admin_read is True
    assert deps.batches == (tuple(range(1, 101)), (*range(101, 151), 2**63 - 1))
    assert access.collect_workorder_dependencies([]) == access.WorkOrderDependencies(False, ())


def test_private_marker_collection_limits_and_atomic_failure():
    sources = [item_marker(list(range(i, i + 100))) for i in range(1, 1001, 100)]
    assert len(access.collect_workorder_dependencies(sources).batches) == 10
    with pytest.raises(ValueError):
        access.collect_workorder_dependencies(sources + [item_marker([1001])])
    with pytest.raises(ValueError):
        access.collect_workorder_dependencies([{"kind": "workorder_read"}] * 1001)
    with pytest.raises(ValueError):
        access.collect_workorder_dependencies([item_marker([1]), item_marker([False])])
    for invalid in (None, {}, [None], [{"kind": []}]):
        with pytest.raises(ValueError):
            access.collect_workorder_dependencies(invalid)


@pytest.mark.parametrize("marker", [
    {"kind": "workorder_read"}, item_marker([81]),
    {"kind": "workorder_item_read", "work_order_ids": [81],
     "document_id": 81, "filename": "forged.pdf", "page_number": 1},
    {"kind": []},
])
def test_workorder_history_remains_fail_closed(marker):
    message = {"role": "assistant", "content": "private", "sources": [marker]}
    assert access.referenced_document_ids([message]) == set()
    assert not access.message_is_accessible(message, {81, -1, -2, -3})
    masked = access.mask_inaccessible_messages([message], {81})[0]
    assert masked["content"] == access.REVOKED_MESSAGE and masked["sources"] == []


@pytest.mark.asyncio
async def test_live_workorder_decisions_independent(monkeypatch):
    sources = [{"kind": "workorder_read"}, item_marker([81, 82])]
    admin = AsyncMock(side_effect=HTTPException(403))
    items = AsyncMock()
    monkeypatch.setattr(auth, "authorize_workorder_admin_read", admin)
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    decision = await access.resolve_workorder_access(ADMIN, 3, "fixture", sources)
    assert decision == access.WorkOrderAccess(False, frozenset({81, 82}))
    assert access.workorder_sources_accessible([item_marker([81])], decision)
    assert not access.workorder_sources_accessible(sources, decision)
    assert not access.workorder_sources_accessible([item_marker([83])], decision)
    admin.assert_awaited_once_with(user=ADMIN, complex_id=3, access_token="fixture")
    items.assert_awaited_once_with(user=ADMIN, complex_id=3, access_token="fixture", work_order_ids=[81, 82])


@pytest.mark.asyncio
async def test_denied_batch_does_not_grant_or_retry(monkeypatch):
    sources = [item_marker(list(range(1, 101))), item_marker([101, 102])]
    admin = AsyncMock()
    items = AsyncMock(side_effect=[HTTPException(403), None])
    monkeypatch.setattr(auth, "authorize_workorder_admin_read", admin)
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    decision = await access.resolve_workorder_access(TECH, 3, "fixture", sources)
    assert decision == access.WorkOrderAccess(False, frozenset({101, 102}))
    assert not access.workorder_sources_accessible([item_marker([1, 101])], decision)
    assert access.workorder_sources_accessible([item_marker([102])], decision)
    assert items.await_count == 2
    admin.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("status", [401, 422, 503])
async def test_live_workorder_failure_aborts_resolution(monkeypatch, status):
    items = AsyncMock(side_effect=[None, HTTPException(status)])
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    sources = [item_marker(list(range(1, 101))), item_marker([101])]
    with pytest.raises(HTTPException) as exc:
        await access.resolve_workorder_access(TECH, 3, "fixture", sources)
    assert exc.value.status_code == status
    assert items.await_count == 2


@pytest.mark.asyncio
async def test_workorder_no_network_for_invalid_or_absent_dependencies(monkeypatch):
    admin = AsyncMock()
    items = AsyncMock()
    monkeypatch.setattr(auth, "authorize_workorder_admin_read", admin)
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    for sources in ([], [item_marker([True])], [{"kind": "workorder_read"}]):
        decision = await access.resolve_workorder_access(TECH, 3, "fixture", sources)
        assert decision == access.WorkOrderAccess()
    admin.assert_not_awaited()
    items.assert_not_awaited()
    assert access.workorder_sources_accessible([], None)
    assert not access.workorder_sources_accessible([item_marker([True])], None)
    assert not access.workorder_sources_accessible([item_marker([1])], None)


@pytest.mark.asyncio
async def test_workorder_recheck_observes_revocation(monkeypatch):
    items = AsyncMock(side_effect=[None, HTTPException(403)])
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    sources = [item_marker([81])]
    await access.require_workorder_sources(TECH, 3, "fixture", sources)
    with pytest.raises(HTTPException) as exc:
        await access.require_workorder_sources(TECH, 3, "fixture", sources)
    assert exc.value.status_code == 403
    assert items.await_count == 2


@pytest.mark.asyncio
async def test_admin_list_grant_does_not_grant_items(monkeypatch):
    admin = AsyncMock()
    items = AsyncMock(side_effect=HTTPException(403))
    monkeypatch.setattr(auth, "authorize_workorder_admin_read", admin)
    monkeypatch.setattr(resource, "authorize_workorder_items", items)
    sources = [{"kind": "workorder_read"}, item_marker([81])]
    decision = await access.resolve_workorder_access(ADMIN, None, "fixture", sources)
    assert decision == access.WorkOrderAccess(True, frozenset())
    assert access.workorder_sources_accessible([sources[0]], decision)
    assert not access.workorder_sources_accessible(sources, decision)


@pytest.mark.asyncio
async def test_workorder_candidate_pairs_live_filter(monkeypatch):
    check = AsyncMock(side_effect=[HTTPException(403), None])
    monkeypatch.setattr(resource, "authorize_workorder_items", check)
    first = [{"role": "user", "content": "question 1"},
             {"role": "assistant", "content": "secret", "sources": [item_marker(list(range(1, 101)))]}]
    second = [{"role": "user", "content": "question 2"},
              {"role": "assistant", "content": "allowed", "sources": [item_marker([101])]}]
    ordinary = [{"role": "user", "content": "hello"}, {"role": "assistant", "content": "world", "sources": []}]
    rows = first + second + ordinary
    assert access.filter_history_messages(rows, set()) == ordinary
    candidates = access.filter_history_messages(rows, set(), pending_workorder=True)
    assert candidates == rows
    filtered = await access.filter_workorder_history(candidates, user=TECH, complex_id=3, access_token="fixture")
    assert filtered == second + ordinary
    assert check.await_count == 2


@pytest.mark.asyncio
async def test_workorder_history_outage_never_returns_candidates(monkeypatch):
    monkeypatch.setattr(resource, "authorize_workorder_items", AsyncMock(side_effect=HTTPException(503)))
    rows = [{"role": "user", "content": "question"},
            {"role": "assistant", "content": "secret", "sources": [item_marker([81])]}]
    with pytest.raises(HTTPException) as exc:
        await access.filter_workorder_history(rows, user=TECH, complex_id=3, access_token="fixture")
    assert exc.value.status_code == 503


def test_private_markers_not_in_model_history():
    from app.conversations.history import build_conversation_history, selected_history_sources
    markers = [{"kind": "workorder_read"}, item_marker([81]), {"kind": "asset_read"}, {"kind": "inventory_read"}]
    rows = [{"role": "user", "content": "question"},
            {"role": "assistant", "content": "answer", "sources": markers}]
    turns = build_conversation_history(rows)
    assert turns[-1].content == "answer"
    assert selected_history_sources(rows, turns) == markers
    assert access.mask_inaccessible_messages(rows, set())[-1]["sources"] == []


def test_candidate_filter_does_not_bypass_other_acl_or_bad_marker():
    def pair(sources):
        return [{"role": "user", "content": "q"},
                {"role": "assistant", "content": "secret", "sources": sources}]
    assert not access.filter_history_messages(pair([item_marker([True])]), set(), pending_workorder=True)
    assert not access.filter_history_messages(pair([item_marker([81]), {"kind": "asset_read"}]), set(), pending_workorder=True)


def test_summary_workorder_acl_is_pending_only_with_explicit_gate():
    from app.conversations import incremental_summary as summary
    scope = dict(member_id=1, organization_id=2, complex_id=3, role="TECHNICIAN")
    sources = [item_marker([81])]
    assert not summary._accessible(None, sources, scope)
    assert summary._accessible(None, sources, scope, pending_workorder=True)
    assert not summary._accessible(None, [item_marker([True])], scope, pending_workorder=True)


def test_revoked_summary_invalidated_outside_db(monkeypatch):
    from contextlib import contextmanager
    from app.conversations import incremental_summary as summary
    from unittest.mock import Mock
    active = False
    state = {"sources": [item_marker([81])], "version": 2,
             "generation": "fixture", "summarized_until_seq": 4, "summary": "private"}
    @contextmanager
    def db():
        nonlocal active
        assert not active
        active = True
        try:
            yield None
        finally:
            active = False
    def check(sources):
        assert not active
        return False
    monkeypatch.setattr(summary, "connect_database", db)
    monkeypatch.setattr(summary.repo, "get_summary", Mock(return_value=state))
    delete = Mock(return_value=False)
    monkeypatch.setattr(summary.repo, "delete_summary", delete)
    llm = Mock()
    monkeypatch.setattr(summary, "get_llm", llm)
    assert summary.load_or_refresh_summary(conversation_id="fixture", member_id=1,
        organization_id=2, complex_id=3, role="TECHNICIAN", before_sequence=10,
        token_budget=500, model_name="fixture", workorder_check=check) == ([], [], 0)
    assert delete.call_args.kwargs["expected_version"] == 2
    assert delete.call_args.kwargs["expected_generation"] == "fixture"
    llm.assert_not_called()


def test_workorder_public_projection_and_replay():
    markers = [item_marker([81]), {"kind": "workorder_read"}]
    message = {"role": "assistant", "content": "private", "sources": markers}
    response = {"assistant_message": message}
    scope = dict(member_id=1, organization_id=2, complex_id=3, role="ADMIN")
    allowed = access.WorkOrderAccess(True, frozenset({81}))
    for decision in (None, access.WorkOrderAccess(True), access.WorkOrderAccess(False, frozenset({81}))):
        result = access.mask_cached_response(response, None, **scope, workorder_access=decision)
        assert result["assistant_message"]["content"] == access.REVOKED_MESSAGE
        assert result["assistant_message"]["sources"] == []
    result = access.mask_cached_response(response, None, **scope, workorder_access=allowed)
    assert result["assistant_message"]["content"] == "private"
    assert result["assistant_message"]["sources"] == []
    assert message["sources"] == markers


# Phase 2d-2: staged tools; no live MCP registration.
from app.agent.tools import workorder_tools as wt


def tool_payload(name="get_work_order", **changes):
    row = dict(id=81, organizationId=2, complexId=3, locationId=5, assetId=6,
               title="Pump", status="ASSIGNED", priority="HIGH",
               createdAt="2026-12-09T00:00:00Z", updatedAt="2026-12-09T00:00:00Z",
               assignedTo=1, description="private") | changes
    meta = dict(sourceService="workorder", visibility="complex", checkedAt="2026-12-09T00:00:00Z")
    if name == "get_work_order":
        return dict(ok=True, data=row, meta=meta | {"resourceId": "81"})
    return dict(ok=True, data=dict(items=[row], count=1, truncated=False), meta=meta | {"resourceIds": ["81"]})


@pytest.mark.parametrize("changes", [{"id": True}, {"id": 82}, {"organizationId": 9},
    {"complexId": True}, {"complexId": 9}, {"status": "UNKNOWN"}, {"priority": "UNKNOWN"},
    {"createdAt": "invalid"}, {"assetId": False}, {"title": ""}])
def test_staged_workorder_rejects_invalid_payload(changes):
    with pytest.raises(HTTPException) as exc:
        wt.validate_workorder_result("get_work_order", {"workOrderId": 81}, tool_payload(**changes), 2, 3)
    assert exc.value.status_code == 503


@pytest.mark.asyncio
@pytest.mark.parametrize("user,name", [(ADMIN, "search_work_orders"), (TECH, "get_my_work_orders"),
                                      (TECH, "get_work_order"), (ADMIN, "get_work_order")])
@pytest.mark.parametrize("revoked", [False, True])
async def test_staged_workorder_checks_and_markers(monkeypatch, user, name, revoked):
    monkeypatch.setattr(wt, "get_settings", lambda: SimpleNamespace(mcp_tools_enabled=True, mcp_service_key="x"*43))
    admin = AsyncMock()
    member = AsyncMock()
    item = AsyncMock(side_effect=([None, HTTPException(403)] if name == "get_work_order" else [HTTPException(403)]) if revoked else None)
    transport = AsyncMock(return_value=tool_payload(name))
    monkeypatch.setattr(wt, "authorize_workorder_admin_read", admin)
    monkeypatch.setattr(wt, "authorize_workorder_my_read", member)
    monkeypatch.setattr(wt, "authorize_workorder_items", item)
    monkeypatch.setattr(wt, "invoke_tool", transport)
    sources = []
    tools = wt.create_workorder_tools(user=user, complex_id=3, access_token="fixture", sources=sources)
    assert {t.name for t in tools} == {"get_work_order", "search_work_orders" if user.role == "ADMIN" else "get_my_work_orders"}
    target = next(t for t in tools if t.name == name)
    args = {"workOrderId": 81} if name == "get_work_order" else {"limit": 10}
    if revoked:
        with pytest.raises(HTTPException) as exc:
            await target.ainvoke(args)
        assert exc.value.status_code == 403 and sources == []
    else:
        result = json.loads(await target.ainvoke(args))
        row = result["data"] if name == "get_work_order" else result["data"]["items"][0]
        assert "assignedTo" not in row and "description" not in row
        assert sources == ([{"kind": "workorder_read"}] if name == "search_work_orders" else [{"kind": "workorder_my_read"}] if name == "get_my_work_orders" else []) + [item_marker([81])]
    assert transport.await_count == 1
    assert item.await_count == (2 if name == "get_work_order" else 1)
    assert item.await_args.kwargs["work_order_ids"] == [81]
    assert admin.await_count == (2 if name == "search_work_orders" else 0)
    assert member.await_count == (2 if name == "get_my_work_orders" else 0)


@pytest.mark.asyncio
async def test_staged_workorder_precheck_denies_before_transport(monkeypatch):
    monkeypatch.setattr(wt, "get_settings", lambda: SimpleNamespace(mcp_tools_enabled=True, mcp_service_key="x"*43))
    monkeypatch.setattr(wt, "authorize_workorder_items", AsyncMock(side_effect=HTTPException(403)))
    transport = AsyncMock()
    monkeypatch.setattr(wt, "invoke_tool", transport)
    sources = []
    target = wt.create_workorder_tools(user=TECH, complex_id=3, access_token="fixture", sources=sources)[0]
    with pytest.raises(HTTPException):
        await target.ainvoke({"workOrderId": 81})
    transport.assert_not_awaited()
    assert not sources


@pytest.mark.asyncio
async def test_staged_empty_technician_list_has_live_marker(monkeypatch):
    monkeypatch.setattr(wt, "get_settings", lambda: SimpleNamespace(mcp_tools_enabled=True, mcp_service_key="x"*43))
    monkeypatch.setattr(wt, "authorize_workorder_my_read", AsyncMock())
    payload = tool_payload("get_my_work_orders")
    payload["data"] = {"items": [], "count": 0, "truncated": False}
    payload["meta"]["resourceIds"] = []
    monkeypatch.setattr(wt, "invoke_tool", AsyncMock(return_value=payload))
    sources = []
    result = json.loads(await wt.create_workorder_tools(user=TECH, complex_id=3, access_token="fixture", sources=sources)[1].ainvoke({}))
    assert result["data"] == {"items": [], "count": 0, "truncated": False}
    assert sources == [{"kind": "workorder_my_read"}]


@pytest.mark.asyncio
@pytest.mark.parametrize("changes,status", [
    ({},None), ({"role":"ADMIN"},403), ({"memberId":9},403),
    ({"complexId":4},403), ({"membershipId":True},503),
    ({"accountType":"HOUSEHOLD"},403), ({"allowed":False},403),
    ({"operation":"WORKORDER_ADMIN_READ"},403), ({"operation":None},403),
])
async def test_technician_list_exact_live_scope(monkeypatch, changes, status):
    monkeypatch.setattr(auth,"get_settings",lambda:SimpleNamespace(ai_authz_key="x"*43))
    data=dict(allowed=True,memberId=1,organizationId=2,complexId=3,membershipId=4,
              accountType="PERSONAL",organizationKind="BUILDING",role="TECHNICIAN",operation="WORKORDER_READ")|changes
    check=AsyncMock(return_value=httpx.Response(200,json={"success":True,"data":data}))
    monkeypatch.setattr(auth,"_request_member_authorization",check)
    if status:
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_workorder_my_read(user=TECH,complex_id=3,access_token="fixture")
        assert exc.value.status_code==status
    else:
        await auth.authorize_workorder_my_read(user=TECH,complex_id=3,access_token="fixture")
    check.assert_awaited_once_with(access_token="fixture",organization_id=2,complex_id=3,workorder_my_read=True)


@pytest.mark.asyncio
@pytest.mark.parametrize("status",[403,503])
async def test_my_marker_revocation_history_and_replay(monkeypatch,status):
    marker={"kind":"workorder_my_read"}
    check=AsyncMock(side_effect=[None,HTTPException(status)])
    monkeypatch.setattr(auth,"authorize_workorder_my_read",check)
    decision=await access.resolve_workorder_access(TECH,3,"fixture",[marker])
    assert decision.my_read and not decision.admin_read
    messages=[{"role":"user","content":"mine"},{"role":"assistant","content":"none","sources":[marker]}]
    assert access.mask_inaccessible_messages(messages,set(),workorder_access=decision)[1]["sources"]==[]
    assert access.has_workorder_dependency([marker])
    assert access.referenced_document_ids(messages)==set()
    if status==503:
        with pytest.raises(HTTPException) as exc:
            await access.resolve_workorder_access(TECH,3,"fixture",[marker])
        assert exc.value.status_code==503
    else:
        denied=await access.resolve_workorder_access(TECH,3,"fixture",[marker])
        assert not access.workorder_sources_accessible([marker],denied)
        assert access.mask_inaccessible_messages(messages,set(),workorder_access=denied)[1]["content"]==access.REVOKED_MESSAGE
    assert not access.workorder_sources_accessible([marker],access.WorkOrderAccess(True))
    assert not access.workorder_sources_accessible([marker,item_marker([81])],decision)


def test_my_marker_strict_and_hidden_from_model():
    from app.conversations.history import build_conversation_history
    marker={"kind":"workorder_my_read"}
    assert access.collect_workorder_dependencies([marker]).my_read
    with pytest.raises(ValueError):
        access.parse_workorder_marker(marker|{"memberId":1})
    assert build_conversation_history([{"role":"assistant","content":"none","sources":[marker]}])[0].content=="none"


@pytest.mark.parametrize("user,expected,forbidden", [
    (ADMIN, "search_work_orders", "get_my_work_orders"),
    (TECH, "get_my_work_orders", "search_work_orders"),
])
def test_active_workorder_prompt_is_role_specific(monkeypatch,user,expected,forbidden):
    from app.agent.orchestrator import build_system_message
    monkeypatch.setattr(wt,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,mcp_service_key="x"*43))
    names={t.name for t in wt.create_workorder_tools(user=user,complex_id=3,access_token="fixture",sources=[])}
    message=build_system_message(user=user,available_tool_names=names | {"search_parts","search_facility_manuals"})
    assert expected in message["content"] and forbidden not in message["content"]
    assert "get_work_order" in message["content"]
    assert "search_parts" in message["content"] and "search_facility_manuals" in message["content"]


@pytest.mark.asyncio
@pytest.mark.parametrize("revoked",[False,True])
async def test_active_start_workorder_dependency_before_persist(monkeypatch,revoked):
    import asyncio
    from contextlib import contextmanager
    from uuid import uuid4
    from unittest.mock import Mock
    from app.conversations import service
    from app.api.dependencies import authorization
    from app.integrations import workorder_authorization
    marker={"kind":"workorder_my_read"}
    body=SimpleNamespace(complex_id=3,message="mine",top_k=3)
    monkeypatch.setattr(service,"claim_request",lambda **kw:("owner",None))
    monkeypatch.setattr(service,"_recheck_chat_permission",AsyncMock())
    monkeypatch.setattr(service,"_maintain_request_lease",AsyncMock())
    monkeypatch.setattr(service,"_stop_lease_task",AsyncMock())
    monkeypatch.setattr(service,"release_request",Mock())
    for name in ("create_document_tools","create_inventory_tools","create_asset_tools"):
        monkeypatch.setattr(service,name,lambda **kw:[])
    monkeypatch.setattr(wt,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,mcp_service_key="x"*43))
    monkeypatch.setattr(wt,"authorize_workorder_my_read",AsyncMock())
    payload=tool_payload("get_my_work_orders")
    payload["data"]={"items":[],"count":0,"truncated":False}
    payload["meta"]["resourceIds"]=[]
    monkeypatch.setattr(wt,"invoke_tool",AsyncMock(return_value=payload))
    async def run(*args,**kw):
        assert "on_event" not in kw
        tool=next(t for t in kw["extra_tools"] if t.name=="get_my_work_orders")
        await tool.ainvoke({})
        return "none"
    monkeypatch.setattr(service,"run_chat",run)
    check=AsyncMock(side_effect=HTTPException(403) if revoked else None)
    monkeypatch.setattr(authorization,"authorize_workorder_my_read",check)
    @contextmanager
    def db():
        yield None
    monkeypatch.setattr(service,"connect_database",db)
    def save(connection,**kw):
        assert check.await_count>=1 and kw["sources"]==[marker]
        return {"assistant_message":{"role":"assistant","content":"none","sources":list(kw["sources"])}}
    persist=Mock(side_effect=save)
    monkeypatch.setattr(service.repo,"save_started_conversation",persist)
    monkeypatch.setattr(service,"_sanitize_response",lambda response,**kw:
        access.mask_cached_response(response,None,**kw))
    raw=Mock()
    if revoked:
        with pytest.raises(HTTPException) as exc:
            await service.start_conversation_message(body=body,user=TECH,access_token="fixture",
                request_key=uuid4(),on_event=AsyncMock(),on_document_sources=raw)
        assert exc.value.status_code==403
        persist.assert_not_called()
        raw.assert_not_called()
    else:
        result=await service.start_conversation_message(body=body,user=TECH,access_token="fixture",
            request_key=uuid4(),on_event=AsyncMock(),on_document_sources=raw)
        assert result["assistant_message"]["content"]=="none"
        assert result["assistant_message"]["sources"]==[]
        persist.assert_called_once()
        raw.assert_called_once_with([marker])


@pytest.mark.asyncio
async def test_final_technician_chat_recheck_observes_role_revocation(monkeypatch):
    from app.conversations import service
    check=AsyncMock(side_effect=[None,HTTPException(403)])
    monkeypatch.setattr(service,"authorize_document_access",check)
    await service._recheck_chat_permission(TECH,3,"fixture")
    with pytest.raises(HTTPException) as exc:
        await service._recheck_chat_permission(TECH,3,"fixture")
    assert exc.value.status_code==403
    assert check.await_count==2


@pytest.mark.asyncio
async def test_composite_workorder_inventory_asset_rag_dependencies(monkeypatch):
    from app.conversations import access
    markers=[{"kind":"inventory_read"},{"kind":"asset_read"},
             {"document_id":4,"filename":"manual.pdf","page_number":1}]
    sources=list(markers)
    monkeypatch.setattr(wt,"get_settings",lambda:SimpleNamespace(mcp_tools_enabled=True,mcp_service_key="x"*43))
    monkeypatch.setattr(wt,"authorize_workorder_my_read",AsyncMock())
    monkeypatch.setattr(wt,"authorize_workorder_items",AsyncMock())
    monkeypatch.setattr(wt,"invoke_tool",AsyncMock(side_effect=[tool_payload("get_my_work_orders"),tool_payload("get_work_order")]))
    tools=wt.create_workorder_tools(user=TECH,complex_id=3,access_token="fixture",sources=sources)
    await tools[1].ainvoke({})
    await tools[0].ainvoke({"workOrderId":81})
    assert sources==markers+[{"kind":"workorder_my_read"},item_marker([81])]
    message={"role":"assistant","content":"mixed private answer","sources":sources}
    decision=access.WorkOrderAccess(False,frozenset({81}),True)
    allowed={access._INVENTORY_READ,access._ASSET_READ,4}
    assert access.message_is_accessible(message,allowed,workorder_access=decision)
    for missing in allowed:
        assert not access.message_is_accessible(message,allowed-{missing},workorder_access=decision)
    for denied in (access.WorkOrderAccess(False,frozenset(),True),access.WorkOrderAccess(False,frozenset({81}),False)):
        assert not access.message_is_accessible(message,allowed,workorder_access=denied)
    public=access.mask_inaccessible_messages([message],allowed,workorder_access=decision)[0]
    assert public["sources"]==[markers[2]]
    assert message["sources"]==sources
    # An ADMIN role cannot inherit a technician-list capability by having item grants.
    monkeypatch.setattr(resource,"authorize_workorder_items",AsyncMock())
    decision=await access.resolve_workorder_access(ADMIN,3,"fixture",sources)
    assert not access.workorder_sources_accessible(sources,decision)


@pytest.mark.parametrize("limit",[0,51,True])
def test_independent_workorder_list_rejects_invalid_limit(limit):
    with pytest.raises(HTTPException) as exc:
        wt.validate_workorder_result("get_my_work_orders",{"limit":limit},tool_payload("get_my_work_orders"),2,3)
    assert exc.value.status_code==503


@pytest.mark.asyncio
@pytest.mark.parametrize("changes,expected",[
    ({},None),({"role":"ADMIN"},403),({"operation":"WORKORDER_READ"},403),
    ({"accountType":"HOUSEHOLD"},403),({"complexId":4},403),
    ({"workOrderIds":[81]},403),({"memberId":True},503),
])
async def test_booking_availability_independent_contract(monkeypatch,changes,expected):
    from app.integrations import booking_authorization as booking
    requests=setup(monkeypatch,changes={"operation":"BOOKING_WRITE","accountType":"PERSONAL"}|changes)
    monkeypatch.setattr(booking,"get_settings",resource.get_settings)
    args=dict(user=TECH,complex_id=3,access_token="fixture",work_order_ids=[81,82])
    if expected is None:
        await booking.authorize_booking_availability(**args)
    else:
        with pytest.raises(HTTPException) as exc:
            await booking.authorize_booking_availability(**args)
        assert exc.value.status_code==expected
    assert len(requests)==1 and requests[0].url.path=="/internal/work-orders/booking-availability-check"


def test_booking_marker_is_independent_and_denied_without_decision():
    marker={"kind":"booking_availability_read","work_order_ids":[81]}
    deps=access.collect_workorder_dependencies([marker,item_marker([81])])
    assert deps.booking_batches==((81,),) and deps.batches==((81,),)
    assert not access.workorder_sources_accessible([marker],access.WorkOrderAccess(True,frozenset({81}),True))
    message={"role":"assistant","content":"private","sources":[marker]}
    assert access.referenced_document_ids([message])==set()
    assert access.mask_inaccessible_messages([message],set())[0]["sources"]==[]
    with pytest.raises(ValueError):
        access.parse_workorder_marker(marker|{"document_id":1})


@pytest.mark.asyncio
@pytest.mark.parametrize("user",[ADMIN,TECH])
@pytest.mark.parametrize("revoked",[False,True])
async def test_booking_composite_history_and_replay(monkeypatch,user,revoked):
    from app.integrations import booking_authorization as booking
    check=AsyncMock(side_effect=HTTPException(403) if revoked else None)
    item_check=AsyncMock()
    monkeypatch.setattr(booking,"authorize_booking_availability",check)
    monkeypatch.setattr(resource,"authorize_workorder_items",item_check)
    marker={"kind":"booking_availability_read","work_order_ids":[81]}
    doc={"document_id":4,"filename":"manual.pdf","page_number":1}
    sources=[marker,item_marker([81]),{"kind":"inventory_read"},{"kind":"asset_read"},doc]
    allowed={access._INVENTORY_READ,access._ASSET_READ,4}
    messages=[{"role":"user","content":"schedule"},{"role":"assistant","content":"private slot","sources":sources}]
    decision=await access.resolve_workorder_access(user,3,"fixture",sources)
    check.assert_awaited_once_with(user=user,complex_id=3,access_token="fixture",work_order_ids=[81])
    item_check.assert_awaited_once_with(user=user,complex_id=3,access_token="fixture",work_order_ids=[81])
    assert access.workorder_sources_accessible(sources,decision) is not revoked
    assert access.message_is_accessible(messages[1],allowed,workorder_access=decision) is not revoked
    for missing in allowed:
        assert not access.message_is_accessible(messages[1],allowed-{missing},workorder_access=decision)
    assert not access.workorder_sources_accessible(sources,access.WorkOrderAccess(booking_ids=frozenset({81})))
    filtered=await access.filter_workorder_history(messages,user=user,complex_id=3,access_token="fixture")
    assert filtered==([] if revoked else messages)
    monkeypatch.setattr(access,"get_allowed_document_ids",lambda *args,**kw:allowed)
    replay=access.mask_cached_response({"assistant_message":messages[1]},None,
        member_id=1,organization_id=2,complex_id=3,role=user.role,workorder_access=decision)
    assert replay["assistant_message"]["content"]==(access.REVOKED_MESSAGE if revoked else "private slot")
    assert replay["assistant_message"]["sources"]==([] if revoked else [doc])
    assert messages[1]["sources"]==sources
    if revoked:
        with pytest.raises(HTTPException) as exc:
            await access.require_workorder_sources(user,3,"fixture",sources)
        assert exc.value.status_code==403
    else:
        await access.require_workorder_sources(user,3,"fixture",sources)


@pytest.mark.asyncio
@pytest.mark.parametrize("status",[401,503])
async def test_booking_dependency_failure_never_falls_back(monkeypatch,status):
    from app.integrations import booking_authorization as booking
    check=AsyncMock(side_effect=HTTPException(status))
    fallback=AsyncMock()
    monkeypatch.setattr(booking,"authorize_booking_availability",check)
    monkeypatch.setattr(resource,"authorize_workorder_items",fallback)
    marker={"kind":"booking_availability_read","work_order_ids":[81]}
    with pytest.raises(HTTPException) as exc:
        await access.require_workorder_sources(TECH,3,"fixture",[marker])
    assert exc.value.status_code==status
    fallback.assert_not_awaited()


@pytest.mark.asyncio
async def test_booking_batches_independent_and_bounded(monkeypatch):
    from app.integrations import booking_authorization as booking
    check=AsyncMock(side_effect=[HTTPException(403),None])
    monkeypatch.setattr(booking,"authorize_booking_availability",check)
    markers=[{"kind":"booking_availability_read","work_order_ids":list(range(1,101))},
             {"kind":"booking_availability_read","work_order_ids":[100,101]}]
    decision=await access.resolve_workorder_access(TECH,3,"fixture",markers)
    assert decision.booking_ids==frozenset({101})
    assert check.await_count==2
    assert not access.workorder_sources_accessible(markers,decision)
    assert access.workorder_sources_accessible([{"kind":"booking_availability_read","work_order_ids":[101]}],decision)
