import asyncio

import pytest
from fastapi import HTTPException

from app.conversations.streaming import stream_agent_response
from app.conversations.stream_sessions import DetachedStreamTasks


async def allow_delivery():
    pass


@pytest.mark.asyncio
async def test_disconnect_keeps_producer_running_and_drains_full_queue():
    registry = DetachedStreamTasks()
    release = asyncio.Event()
    queue_full = asyncio.Event()
    completed = asyncio.Event()

    async def execute(on_event):
        await on_event("final_ready", {})
        await on_event("verified_delta", {"text": "first"})
        await release.wait()
        for index in range(100):
            if index == 32:
                queue_full.set()
            await on_event("verified_delta", {"text": "x"})
        completed.set()
        return {"assistant_message": {"content": "first" + "x" * 100}}

    stream = stream_agent_response(
        execute, before_delivery=allow_delivery, buffer_events=True,
        allow_verified_deltas=True, detached_tasks=registry,
    )
    try:
        assert (await anext(stream)).startswith("event: status")
        assert "first" in await asyncio.wait_for(anext(stream), 2)
        # 소비자를 멈춘 상태에서 실제 32개 Queue를 채우고 put 대기를 만든다.
        release.set()
        await asyncio.wait_for(queue_full.wait(), 2)
        assert not completed.is_set()
        await stream.aclose()
        await asyncio.wait_for(completed.wait(), 2)
        await asyncio.sleep(0)
    finally:
        await stream.aclose()
        await registry.shutdown()


@pytest.mark.asyncio
async def test_delivery_denial_still_cancels_detached_producer():
    registry = DetachedStreamTasks()
    cleaned = asyncio.Event()

    async def execute(on_event):
        try:
            await on_event("final_ready", {})
            await on_event("verified_delta", {"text": "private"})
            await asyncio.Future()
        finally:
            cleaned.set()

    async def deny():
        raise HTTPException(403)

    try:
        events = [item async for item in stream_agent_response(
            execute, before_delivery=deny, buffer_events=True,
            allow_verified_deltas=True, detached_tasks=registry,
        )]
        assert "ACCESS_DENIED" in events[-1]
        assert all("private" not in item for item in events)
        assert cleaned.is_set()
    finally:
        await registry.shutdown()


@pytest.mark.asyncio
async def test_shutdown_cancels_detached_work_and_waits_for_cleanup():
    registry = DetachedStreamTasks()
    entered = asyncio.Event()
    cleaned = asyncio.Event()

    async def execute(on_event):
        try:
            await on_event("final_ready", {})
            await on_event("verified_delta", {"text": "first"})
            entered.set()
            await asyncio.Future()
        finally:
            cleaned.set()

    stream = stream_agent_response(
        execute, before_delivery=allow_delivery, buffer_events=True,
        allow_verified_deltas=True, detached_tasks=registry,
    )
    try:
        await anext(stream)
        await asyncio.wait_for(anext(stream), 2)
        await entered.wait()
        await stream.aclose()
        await registry.shutdown()
        assert cleaned.is_set()
    finally:
        await stream.aclose()
        await registry.shutdown()


@pytest.mark.asyncio
async def test_registry_capacity_rejects_without_starting_another_task():
    registry = DetachedStreamTasks(max_tasks=1)
    entered = asyncio.Event()

    async def work():
        entered.set()
        await asyncio.Future()

    try:
        registry.start(work)
        await entered.wait()
        with pytest.raises(HTTPException) as exc:
            registry.start(work)
        assert exc.value.status_code == 503
    finally:
        await registry.shutdown()


@pytest.mark.asyncio
async def test_detachment_requires_delivery_authorization():
    registry = DetachedStreamTasks()

    async def execute(on_event):
        pytest.fail("unauthorized execution")

    stream = stream_agent_response(execute, detached_tasks=registry)
    with pytest.raises(ValueError):
        await anext(stream)
