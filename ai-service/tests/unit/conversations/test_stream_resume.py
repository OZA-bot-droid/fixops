import asyncio
from uuid import uuid4
from unittest.mock import AsyncMock, Mock

import pytest
from fastapi import HTTPException

from app.conversations.streaming import event
from app.conversations.stream_sessions import DetachedStreamTasks, StreamSession
from app.api.routes import conversations as routes
from app.schemas.auth import VerifiedUserContext


async def allow():
    pass


@pytest.mark.asyncio
async def test_resume_replays_prefix_and_live_frames_without_duplicate_producer():
    registry = DetachedStreamTasks()
    release = asyncio.Event()
    calls = 0

    async def produce():
        nonlocal calls
        calls += 1
        yield event("delta", {"text": "first"})
        await release.wait()
        yield event("delta", {"text": " second"})
        yield event("done", {"success": True})

    session = registry.start_session("key", "hash", [], produce)
    first = session.subscribe(allow)
    second = session.subscribe(allow)
    try:
        assert "first" in await asyncio.wait_for(anext(first), 2)
        await first.aclose()
        assert registry.start_session("key", "hash", [], produce) is session
        assert "first" in await asyncio.wait_for(anext(second), 2)
        release.set()
        remaining = [frame async for frame in second]
        assert " second" in remaining[0]
        assert remaining[-1].startswith("event: done")
        assert calls == 1
        await asyncio.sleep(0)
        assert registry.get_session("key") is None
    finally:
        await first.aclose()
        await second.aclose()
        await registry.shutdown()


@pytest.mark.asyncio
async def test_same_key_different_payload_is_rejected():
    registry = DetachedStreamTasks()

    async def produce():
        await asyncio.Future()
        yield ""

    try:
        registry.start_session("key", "one", [], produce)
        with pytest.raises(HTTPException) as exc:
            registry.start_session("key", "two", [], produce)
        assert exc.value.status_code == 409
    finally:
        await registry.shutdown()


@pytest.mark.asyncio
async def test_replay_rechecks_access_and_never_delivers_denied_frame():
    session = StreamSession("hash", [])
    session.publish(event("delta", {"text": "private"}))

    async def deny():
        raise HTTPException(403)

    frames = [frame async for frame in session.subscribe(deny)]
    assert len(frames) == 1
    assert "ACCESS_DENIED" in frames[0]
    assert "private" not in frames[0]


@pytest.mark.asyncio
async def test_failure_during_replay_auth_discards_buffered_data():
    session = StreamSession("hash", [])
    session.publish(event("delta", {"text": "private"}))

    async def revoke():
        session.fail(event("error", {"code": "ACCESS_DENIED"}))

    frames = [frame async for frame in session.subscribe(revoke)]
    assert len(frames) == 1
    assert "private" not in frames[0]


@pytest.mark.asyncio
async def test_buffer_overflow_fails_closed():
    session = StreamSession("hash", [], max_bytes=10)
    with pytest.raises(HTTPException) as exc:
        session.publish(event("delta", {"text": "long"}))
    assert exc.value.status_code == 503
    assert not session.frames


@pytest.mark.asyncio
async def test_missing_resume_does_not_start_generation(monkeypatch):
    user = VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN")
    monkeypatch.setattr(routes, "load_owned_conversation", Mock(return_value={"complex_id": None}))
    monkeypatch.setattr(routes, "require_chat_scope", AsyncMock())
    monkeypatch.setattr(routes, "detached_stream_tasks", DetachedStreamTasks())
    monkeypatch.setattr(routes, "load_completed_message_request", Mock(return_value=None))
    send = AsyncMock()
    monkeypatch.setattr(routes, "send_conversation_message", send)
    with pytest.raises(HTTPException) as exc:
        await routes.resume_message_stream(uuid4(), uuid4(), user, "token")
    assert exc.value.status_code == 404
    send.assert_not_awaited()


@pytest.mark.asyncio
async def test_completed_resume_uses_saved_message_pair_not_agent(monkeypatch):
    from app.schemas.success import build_success_response

    user = VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN")
    conversation_id = uuid4()
    request_key = uuid4()
    messages = [
        {
            "id": str(uuid4()), "conversation_id": str(conversation_id),
            "sequence_number": index, "role": role,
            "content": content, "sources": [],
            "created_at": "2026-12-14T00:00:00Z",
        }
        for index, role, content in ((1, "user", "question"), (2, "assistant", "saved answer"))
    ]
    saved = {"user_message": messages[0], "assistant_message": messages[1]}
    monkeypatch.setattr(routes, "load_owned_conversation", Mock(return_value={"complex_id": None}))
    monkeypatch.setattr(routes, "require_chat_scope", AsyncMock())
    monkeypatch.setattr(routes, "require_stream_document_access", AsyncMock())
    # Even if an active session still exists, the committed DB pair wins.
    registry = DetachedStreamTasks()
    session = StreamSession("hash", [], role=user.role, question="question")
    session.publish(event("delta", {"text": "duplicate answer"}))
    registry._sessions[routes._message_stream_key(user, conversation_id, request_key)] = session
    monkeypatch.setattr(routes, "detached_stream_tasks", registry)
    load = Mock(return_value=saved)
    monkeypatch.setattr(routes, "load_completed_message_request", load)
    monkeypatch.setattr(routes, "get_conversation_detail", AsyncMock(
        return_value=build_success_response({"messages": messages}),
    ))
    send = AsyncMock()
    monkeypatch.setattr(routes, "send_conversation_message", send)

    response = await routes.resume_message_stream(conversation_id, request_key, user, "new-token")
    frames = [frame async for frame in response.body_iterator]
    assert len(frames) == 1
    assert frames[0].startswith("event: done")
    assert "saved answer" in frames[0]
    load.assert_called_once_with(
        member_id=1, organization_id=1, conversation_id=conversation_id, request_key=request_key,
    )
    send.assert_not_awaited()


@pytest.mark.asyncio
async def test_resume_cannot_use_another_members_active_session(monkeypatch):
    user = VerifiedUserContext(member_id=2, organization_id=1, role="ADMIN")
    conversation_id = uuid4()
    request_key = uuid4()
    registry = DetachedStreamTasks()
    original = VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN")

    async def produce():
        yield event("delta", {"text": "private"})
        await asyncio.Future()

    registry.start_session(
        routes._message_stream_key(original, conversation_id, request_key),
        "hash", [], produce,
    )
    monkeypatch.setattr(routes, "detached_stream_tasks", registry)
    monkeypatch.setattr(routes, "load_owned_conversation", Mock(return_value=None))
    load = Mock()
    monkeypatch.setattr(routes, "load_completed_message_request", load)
    try:
        with pytest.raises(HTTPException) as exc:
            await routes.resume_message_stream(conversation_id, request_key, user, "token")
        assert exc.value.status_code == 404
        load.assert_not_called()
    finally:
        await registry.shutdown()


@pytest.mark.asyncio
async def test_active_resume_uses_new_subscriber_credentials(monkeypatch):
    user = VerifiedUserContext(member_id=1, organization_id=1, role="TECHNICIAN")
    conversation_id, request_key = uuid4(), uuid4()
    registry = DetachedStreamTasks()
    sources = [{"kind": "access_dependencies"}]
    release = asyncio.Event()

    async def produce():
        yield event("delta", {"text": "buffered"})
        await release.wait()
        yield event("done", {"success": True})

    registry.start_session(
        routes._message_stream_key(user, conversation_id, request_key), "hash", sources, produce,
        role=user.role,
    )
    monkeypatch.setattr(routes, "detached_stream_tasks", registry)
    monkeypatch.setattr(routes, "load_owned_conversation", Mock(return_value={"complex_id": 3}))
    monkeypatch.setattr(routes, "require_chat_scope", AsyncMock())
    monkeypatch.setattr(routes, "load_completed_message_request", Mock(return_value=None))
    check = AsyncMock(side_effect=HTTPException(403))
    monkeypatch.setattr(routes, "require_stream_document_access", check)
    try:
        response = await routes.resume_message_stream(conversation_id, request_key, user, "new-token")
        frames = [frame async for frame in response.body_iterator]
        assert len(frames) == 1 and "ACCESS_DENIED" in frames[0]
        assert "buffered" not in frames[0]
        check.assert_awaited_once_with(user, 3, "new-token", sources)
    finally:
        release.set()
        await registry.shutdown()


@pytest.mark.asyncio
async def test_buffered_deltas_preserve_order():
    session = StreamSession("hash", [])
    session.publish(event("delta", {"text": "first"}))
    session.publish(event("delta", {"text": " second"}))
    session.publish(event("status", {"stage": "generating_answer"}))
    session.publish(event("delta", {"text": " third"}))
    session.publish(event("done", {"success": True}))
    check = AsyncMock()
    frames = [frame async for frame in session.subscribe(check)]
    assert len(frames) == 4
    assert "first second" in frames[0]
    assert frames[1].startswith("event: status")
    assert " third" in frames[2]
    assert frames[3].startswith("event: done")
    assert check.await_count == 4


@pytest.mark.asyncio
async def test_changed_role_cannot_join_existing_session():
    registry = DetachedStreamTasks()

    async def produce():
        await asyncio.Future()
        yield ""

    try:
        registry.start_session("key", "hash", [], produce, role="ADMIN")
        with pytest.raises(HTTPException) as exc:
            registry.start_session("key", "hash", [], produce, role="TECHNICIAN")
        assert exc.value.status_code == 403
    finally:
        await registry.shutdown()



@pytest.mark.asyncio
async def test_pending_question_is_replayed_only_to_authorized_resume_subscriber():
    session = StreamSession("hash", [], question="pending question")
    session.publish(event("delta", {"text": "answer"}))
    session.publish(event("done", {"success": True}))
    check = AsyncMock()
    original = [frame async for frame in session.subscribe(check)]
    resumed = [frame async for frame in session.subscribe(check, include_question=True)]
    assert len(original) == 2
    assert "pending question" not in "".join(original)
    assert resumed[0].startswith("event: pending_user")
    assert "pending question" in resumed[0]
    assert resumed[1:] == original

    denied = AsyncMock(side_effect=HTTPException(403))
    frames = [frame async for frame in session.subscribe(denied, include_question=True)]
    assert len(frames) == 1 and "ACCESS_DENIED" in frames[0]
    assert "pending question" not in frames[0]
    assert "answer" not in frames[0]


@pytest.mark.asyncio
async def test_active_resume_restores_question_without_restarting_agent(monkeypatch):
    user = VerifiedUserContext(member_id=1, organization_id=1, role="ADMIN")
    conversation_id, request_key = uuid4(), uuid4()
    session = StreamSession("hash", [], role=user.role, question="original question")
    session.publish(event("delta", {"text": "partial answer"}))
    session.publish(event("done", {"success": True}))
    registry = DetachedStreamTasks()
    registry._sessions[routes._message_stream_key(user, conversation_id, request_key)] = session
    monkeypatch.setattr(routes, "detached_stream_tasks", registry)
    monkeypatch.setattr(routes, "load_owned_conversation", Mock(return_value={"complex_id": None}))
    monkeypatch.setattr(routes, "require_chat_scope", AsyncMock())
    monkeypatch.setattr(routes, "require_stream_document_access", AsyncMock())
    monkeypatch.setattr(routes, "load_completed_message_request", Mock(return_value=None))
    send = AsyncMock()
    monkeypatch.setattr(routes, "send_conversation_message", send)
    response = await routes.resume_message_stream(conversation_id, request_key, user, "token")
    frames = [frame async for frame in response.body_iterator]
    assert frames[0].startswith("event: pending_user")
    assert "original question" in frames[0]
    assert "partial answer" in frames[1]
    send.assert_not_awaited()
