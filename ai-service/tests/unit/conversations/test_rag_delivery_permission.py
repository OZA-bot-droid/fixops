import pytest
from unittest.mock import AsyncMock
from fastapi import HTTPException
from contextlib import nullcontext
from unittest.mock import Mock

from app.api.routes import conversations as routes
from app.conversations import access
from app.conversations.access import effective_document_role, filter_history_messages, mask_inaccessible_messages, REVOKED_MESSAGE
from app.conversations.streaming import stream_agent_response
from app.schemas.auth import VerifiedUserContext

ADMIN=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")
LISTING={"kind":"document_listing","document_ids":[]}
SOURCE={"document_id":4,"filename":"manual.pdf","page_number":1}

@pytest.mark.asyncio
async def test_revoked_grant_filters_history_and_masks_listing(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    monkeypatch.setattr(access,"authorize_document_management",check)
    assert await effective_document_role(ADMIN,3,"fixture")=="USER"
    messages=[{"role":"user","content":"manual"},{"role":"assistant","content":"private","sources":[SOURCE]},
              {"role":"user","content":"list"},{"role":"assistant","content":"private list","sources":[LISTING]},
              {"role":"user","content":"hello"},{"role":"assistant","content":"hello","sources":[]}]
    assert filter_history_messages(messages,set())==messages[-2:]
    masked=mask_inaccessible_messages(messages,set())
    assert masked[1]["content"]==masked[3]["content"]==REVOKED_MESSAGE
    assert masked[5]["content"]=="hello"

@pytest.mark.asyncio
async def test_dependency_outage_not_downgraded(monkeypatch):
    monkeypatch.setattr(access,"authorize_document_management",AsyncMock(side_effect=HTTPException(status_code=503)))
    with pytest.raises(HTTPException) as exc:
        await effective_document_role(ADMIN,3,"fixture")
    assert exc.value.status_code==503

@pytest.mark.asyncio
async def test_hidden_listing_dependency_blocks_delivery(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    monkeypatch.setattr(routes,"require_document_sources",check)
    async def execute(on_event):
        await on_event("delta",{"text":"unverified private token"})
        return {"assistant_message":{"content":"private listing","sources":[]}}
    async def before():
        await routes.require_stream_document_access(ADMIN,3,"fixture",[LISTING])
    events=[e async for e in stream_agent_response(execute,before_delivery=before,buffer_events=True)]
    assert any("ACCESS_DENIED" in e for e in events)
    assert not any("private" in e or "event: done" in e or "event: delta" in e for e in events)
    check.assert_awaited_once_with(ADMIN,3,"fixture",[LISTING])

@pytest.mark.asyncio
async def test_plain_chat_does_not_require_document_grant(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    monkeypatch.setattr(routes,"require_document_sources",check)
    await routes.require_stream_document_access(ADMIN,3,"fixture",[])
    check.assert_not_awaited()

@pytest.mark.asyncio
async def test_revocation_between_delta_and_done():
    check=AsyncMock(side_effect=[None,HTTPException(status_code=403)])
    async def execute(on_event):
        await on_event("delta",{"text":"unverified"})
        return {"assistant_message":{"content":"verified"}}
    events=[e async for e in stream_agent_response(execute,before_delivery=check,buffer_events=True)]
    assert any("verified" in e for e in events)
    assert not any("unverified" in e or "event: done" in e for e in events)
    assert any("ACCESS_DENIED" in e for e in events)


@pytest.mark.asyncio
@pytest.mark.parametrize("status,code", [(403, "ACCESS_DENIED"), (503, "DEPENDENCY_UNAVAILABLE")])
async def test_workorder_stream_denial_before_delta(monkeypatch, status, code):
    tech = VerifiedUserContext(member_id=1, organization_id=2, role="TECHNICIAN")
    marker = {"kind": "workorder_item_read", "work_order_ids": [81]}
    from unittest.mock import Mock
    db = Mock(side_effect=AssertionError("denied WorkOrder must not open DB"))
    monkeypatch.setattr(routes, "connect_database", db)
    check = AsyncMock(side_effect=HTTPException(status))
    monkeypatch.setattr(access, "authorize_workorder_items", check)
    async def execute(on_event):
        await on_event("delta", {"text": "raw private"})
        return {"assistant_message": {"content": "saved private", "sources": []}}
    async def before():
        await routes.require_stream_document_access(tech, 3, "fixture", [marker])
    events = [e async for e in stream_agent_response(execute, before_delivery=before, buffer_events=True)]
    assert any(code in e for e in events)
    assert not any("private" in e or "event: delta" in e or "event: done" in e for e in events)

    db.assert_not_called()
    check.assert_awaited_once()


@pytest.mark.asyncio
async def test_workorder_stream_success_then_revocation_without_db(monkeypatch):
    from unittest.mock import Mock
    tech = VerifiedUserContext(member_id=1, organization_id=2, role="TECHNICIAN")
    marker = {"kind": "workorder_item_read", "work_order_ids": [81]}
    check = AsyncMock(side_effect=[None, HTTPException(403)])
    monkeypatch.setattr(access, "authorize_workorder_items", check)
    db = Mock(side_effect=AssertionError("WorkOrder-only result must not open DB"))
    monkeypatch.setattr(routes, "connect_database", db)
    async def execute(on_event):
        await on_event("delta", {"text": "unverified raw"})
        return {"assistant_message": {"content": "verified answer", "sources": []}}
    async def before():
        await routes.require_stream_document_access(tech, 3, "fixture", [marker])
    events = [e async for e in stream_agent_response(execute, before_delivery=before, buffer_events=True)]
    assert any("event: delta" in e and "verified answer" in e for e in events)
    assert any("ACCESS_DENIED" in e for e in events)
    assert not any("event: done" in e or "unverified raw" in e for e in events)
    db.assert_not_called()
    assert check.await_count == 2


@pytest.mark.asyncio
@pytest.mark.parametrize("status,code",[(403,"ACCESS_DENIED"),(503,"DEPENDENCY_UNAVAILABLE")])
async def test_booking_stream_revocation_before_delta(monkeypatch,status,code):
    from unittest.mock import Mock
    tech=VerifiedUserContext(member_id=1,organization_id=2,role="TECHNICIAN")
    marker={"kind":"booking_availability_read","work_order_ids":[81]}
    check=AsyncMock(side_effect=HTTPException(status))
    monkeypatch.setattr(access,"authorize_booking_availability",check)
    db=Mock(side_effect=AssertionError("denied booking must not open DB"))
    monkeypatch.setattr(routes,"connect_database",db)
    async def execute(on_event):
        await on_event("delta",{"text":"raw slot"})
        return {"assistant_message":{"content":"private slot","sources":[]}}
    async def before():
        await routes.require_stream_document_access(tech,3,"fixture",[marker])
    events=[e async for e in stream_agent_response(execute,before_delivery=before,buffer_events=True)]
    assert any(code in e for e in events)
    assert not any("slot" in e or "event: delta" in e or "event: done" in e for e in events)
    db.assert_not_called()
    check.assert_awaited_once()


@pytest.mark.asyncio
async def test_booking_stream_revocation_after_delta(monkeypatch):
    from unittest.mock import Mock
    tech=VerifiedUserContext(member_id=1,organization_id=2,role="TECHNICIAN")
    marker={"kind":"booking_availability_read","work_order_ids":[81]}
    check=AsyncMock(side_effect=[None,HTTPException(403)])
    monkeypatch.setattr(access,"authorize_booking_availability",check)
    db=Mock(side_effect=AssertionError("booking-only result must not open DB"))
    monkeypatch.setattr(routes,"connect_database",db)
    async def execute(on_event):
        await on_event("delta",{"text":"raw slot"})
        return {"assistant_message":{"content":"verified slot","sources":[]}}
    async def before():
        await routes.require_stream_document_access(tech,3,"fixture",[marker])
    events=[e async for e in stream_agent_response(execute,before_delivery=before,buffer_events=True)]
    assert any("event: delta" in e and "verified slot" in e for e in events)
    assert any("ACCESS_DENIED" in e for e in events)
    assert not any("raw slot" in e or "event: done" in e for e in events)
    assert check.await_count==2
    db.assert_not_called()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "allowed_ids, expected_allowed",
    [
        ({4, 5}, True),
        ({4}, False),
        (set(), False),
    ],
)
async def test_document_acl_recheck(
    monkeypatch,
    allowed_ids,
    expected_allowed,
):
    """참조한 모든 문서에 접근할 수 있어야 한다."""

    user = VerifiedUserContext(
        member_id=1,
        organization_id=2,
        role="TECHNICIAN",
    )

    sources = [
        {
            "kind": "access_dependencies",
            "ids": [4, 5],
        },
        {
            "kind": "inventory_read",
        },
    ]

    connection = object()

    monkeypatch.setattr(
        access,
        "connect_database",
        lambda: nullcontext(connection),
    )

    check = Mock(return_value=allowed_ids)

    monkeypatch.setattr(
        access,
        "get_allowed_document_ids",
        check,
    )

    if expected_allowed:
        await access.require_document_acl(
            user,
            3,
            sources,
        )

    else:
        with pytest.raises(HTTPException) as exc:
            await access.require_document_acl(
                user,
                3,
                sources,
            )

        assert exc.value.status_code == 403

    check.assert_called_once_with(
        connection,
        document_ids={4, 5},
        member_id=1,
        organization_id=2,
        complex_id=3,
        role="TECHNICIAN",
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "sources",
    [
        [],
        [{"kind": "inventory_read"}],
        [{"kind": "asset_read"}],
    ],
)
async def test_document_acl_skips_unrelated_sources(
    monkeypatch,
    sources,
):
    """문서 접근 권한 의존성이 없으면 DB에 연결하지 않는다."""

    connect = Mock()

    monkeypatch.setattr(
        access,
        "connect_database",
        connect,
    )

    await access.require_document_acl(
        ADMIN,
        3,
        sources,
    )

    connect.assert_not_called()
