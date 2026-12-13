import asyncio

import pytest

from app.conversations.streaming import stream_agent_response


@pytest.mark.asyncio
async def test_closing_stream_cancels_producer_and_waits_for_cleanup():
    cleaned = asyncio.Event()

    async def execute(on_event):
        try:
            await on_event("delta", {"text": "partial"})
            await asyncio.Future()
        finally:
            await asyncio.sleep(0)
            cleaned.set()

    stream = stream_agent_response(execute)
    assert (await anext(stream)).startswith("event: status")
    assert (await anext(stream)).startswith("event: delta")
    await asyncio.wait_for(stream.aclose(), timeout=2)
    assert cleaned.is_set()


@pytest.mark.asyncio
async def test_closing_before_producer_starts_does_not_execute():
    async def execute(on_event):
        pytest.fail("producer must not start")

    stream = stream_agent_response(execute)
    await anext(stream)
    await stream.aclose()


@pytest.mark.asyncio
async def test_revoked_scope_blocks_queued_final_answer():
    from fastapi import HTTPException
    async def execute(on_event):
        return {"assistant_message": {"content": "private answer"}}
    async def denied():
        raise HTTPException(status_code=403, detail="revoked")
    stream = stream_agent_response(execute, before_delivery=denied)
    events = [item async for item in stream]
    assert len(events) == 2
    assert events[1].startswith("event: error")
    assert "ACCESS_DENIED" in events[1]
    assert all("private answer" not in item for item in events)


@pytest.mark.asyncio
async def test_live_scope_rechecked_before_done():
    from fastapi import HTTPException
    checks = 0
    async def execute(on_event):
        return {"assistant_message": {"content": "answer"}}
    async def check():
        nonlocal checks
        checks += 1
        if checks == 2:
            raise HTTPException(status_code=403)
    events = [item async for item in stream_agent_response(execute, before_delivery=check)]
    assert checks == 2
    assert events[-1].startswith("event: error")
    assert not any(item.startswith("event: done") for item in events)


@pytest.mark.asyncio
async def test_verified_stream_delivers_before_completion_and_flushes_without_new_token(monkeypatch):
    from app.conversations import streaming

    monkeypatch.setattr(streaming, "STREAM_CHUNK_INTERVAL", 0.02)
    monkeypatch.setattr(streaming, "STREAM_CHUNK_SIZE", 64)
    release = asyncio.Event()
    checks = []

    async def execute(on_event):
        await on_event("delta", {"text": "raw"})
        await on_event("verified_delta", {"text": "premature"})
        await on_event("final_ready", {})
        await on_event("verified_delta", {"text": "first"})
        await on_event("verified_delta", {"text": " second"})
        await release.wait()
        return {"assistant_message": {"content": "first second"}}

    async def check():
        checks.append(True)

    stream = stream_agent_response(
        execute, before_delivery=check,
        buffer_events=True, allow_verified_deltas=True,
    )
    try:
        assert (await anext(stream)).startswith("event: status")
        first = await asyncio.wait_for(anext(stream), 2)
        assert "first" in first and "raw" not in first and "premature" not in first
        second = await asyncio.wait_for(anext(stream), 2)
        assert " second" in second
        assert len(checks) == 2
        assert not release.is_set()
        release.set()
        assert (await asyncio.wait_for(anext(stream), 2)).startswith("event: done")
        assert len(checks) == 3
    finally:
        await stream.aclose()


@pytest.mark.asyncio
async def test_verified_stream_revocation_cancels_producer():
    from fastapi import HTTPException

    cleaned = asyncio.Event()
    checks = 0

    async def execute(on_event):
        try:
            await on_event("final_ready", {})
            await on_event("verified_delta", {"text": "allowed"})
            await on_event("verified_delta", {"text": "denied"})
            await asyncio.Future()
        finally:
            cleaned.set()

    async def check():
        nonlocal checks
        checks += 1
        if checks == 2:
            raise HTTPException(403)

    events = [item async for item in stream_agent_response(
        execute, before_delivery=check,
        buffer_events=True, allow_verified_deltas=True,
    )]
    assert any("allowed" in item for item in events)
    assert not any("denied" in item or "event: done" in item for item in events)
    assert "ACCESS_DENIED" in events[-1]
    assert cleaned.is_set()


@pytest.mark.asyncio
async def test_verified_stream_final_content_mismatch_blocks_done():
    async def execute(on_event):
        await on_event("final_ready", {})
        await on_event("verified_delta", {"text": "partial"})
        return {"assistant_message": {"content": "different"}}

    async def check():
        pass

    events = [item async for item in stream_agent_response(
        execute, before_delivery=check,
        buffer_events=True, allow_verified_deltas=True,
    )]
    assert "ACCESS_DENIED" in events[-1]
    assert not any("different" in item or "event: done" in item for item in events)


@pytest.mark.asyncio
async def test_parallel_access_checks_wait_for_all_and_preserve_denial():
    from fastapi import HTTPException

    from app.conversations.access import await_access_checks

    entered = asyncio.Event()
    completed = asyncio.Event()

    async def first():
        await entered.wait()
        raise HTTPException(403)

    async def second():
        entered.set()
        await asyncio.sleep(0)
        completed.set()

    with pytest.raises(HTTPException) as exc:
        await asyncio.wait_for(await_access_checks(first(), second()), 2)

    assert exc.value.status_code == 403
    assert completed.is_set()
