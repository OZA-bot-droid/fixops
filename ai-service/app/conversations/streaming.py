"""SSE transport for existing saved and ACL-sanitized conversation responses.

This intentionally streams only AFTER run_chat, persistence, and final ACL masking.
It does not expose unverified LLM tokens or tool output.
"""
import asyncio
import anyio
import json
import logging
from collections.abc import AsyncIterator

from fastapi.encoders import jsonable_encoder
from fastapi import HTTPException

from app.core.exceptions import AIProviderUnavailableError

logger = logging.getLogger(__name__)

def classify_stream_error(exc: Exception) -> dict:
    if isinstance(exc, AIProviderUnavailableError):
        return {
            "code": "AI_PROVIDER_UNAVAILABLE",
            "retryable": True,
        }

    if isinstance(exc, HTTPException):
        if exc.status_code == 409:
            if exc.detail == "Request already processing":
                return {"code": "REQUEST_IN_PROGRESS", "retryable": True}
            if exc.detail == "IDEMPOTENCY_KEY_REUSE":
                return {"code": "IDEMPOTENCY_KEY_REUSE", "retryable": False}

        errors = {
            400: ("INVALID_REQUEST", False),
            401: ("UNAUTHENTICATED", False),
            403: ("ACCESS_DENIED", False),
            404: ("RESOURCE_NOT_FOUND", False),
            409: ("CHAT_CONFLICT", False),
            422: ("INVALID_REQUEST", False),
            429: ("RATE_LIMITED", True),
            503: ("DEPENDENCY_UNAVAILABLE", True),
            504: ("AI_TIMEOUT", True),
        }

        code, retryable = errors.get(
            exc.status_code,
            ("CHAT_STREAM_FAILED", False),
        )

        return {
            "code": code,
            "retryable": retryable,
        }

    return {
        "code": "CHAT_STREAM_FAILED",
        "retryable": False,
    }

def event(name: str, data: dict) -> str:
    return f"event: {name}\ndata: {json.dumps(jsonable_encoder(data), ensure_ascii=False)}\n\n"


async def stream_agent_response(execute, *, before_delivery=None, buffer_events=False) -> AsyncIterator[str]:
    queue = asyncio.Queue(maxsize=32)
    emitted = False

    async def on_event(name, data):
        nonlocal emitted
        if buffer_events:
            return
        if name == "delta":
            emitted = True
        await queue.put((name, data))

    async def produce():
        try:
            result = await execute(on_event)
            if not emitted:
                await queue.put(("delta", {"text": result["assistant_message"]["content"]}))
            await queue.put(("done", {"result": result}))

        except asyncio.CancelledError:
            raise
        except Exception as exc:
            if isinstance(exc, HTTPException) and exc.status_code < 500:
                logger.warning(
                    "Conversation SSE rejected: status=%s",
                    exc.status_code,
                )
            else:
                logger.exception("Conversation SSE execution failed")

            await queue.put(("error", classify_stream_error(exc)))

    yield event("status", {"stage": "generating"})
    task = asyncio.create_task(produce())
    try:
        while True:
            try:
                name, data = await asyncio.wait_for(queue.get(), timeout=15)
            except TimeoutError:
                if before_delivery is not None:
                    try:
                        await before_delivery()
                    except Exception as exc:
                        yield event("error", classify_stream_error(exc))
                        break
                yield ": heartbeat\n\n"
                continue

            if before_delivery is not None and name != "error":
                try:
                    await before_delivery()
                except Exception as exc:
                    yield event("error", classify_stream_error(exc))
                    break
            yield event(name, data)
            if name in ("done", "error"):
                break
    finally:
        task.cancel()
        with anyio.CancelScope(shield=True):
            await asyncio.gather(task, return_exceptions=True)


async def stream_saved_response(execute) -> AsyncIterator[str]:
    # Compatibility for callers using the saved-response interface.
    async def run(_on_event):
        return await execute()
    async for item in stream_agent_response(run):
        yield item
