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
