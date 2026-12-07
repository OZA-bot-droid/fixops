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
