"""SSE transport with live agent events and authoritative persisted completion."""
import asyncio
import anyio
import json
import logging
from collections.abc import AsyncIterator

from fastapi.encoders import jsonable_encoder
from fastapi import HTTPException

from app.schemas.success import build_success_response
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
        """권한 정책에 따라 Agent의 SSE Event를 전달"""

        nonlocal emitted

        # 권한 검증 이전에는 허용된 진행 상태만 전달
        if buffer_events:
            if name != "status" or not isinstance(data, dict):
                return

            stage = data.get("stage")

            if stage not in (
                "generating",
                "tool_running",
                "generating_answer",
            ):
                return

            # 업무 데이터 및 Tool 실행 결과가 포함되지 않도록 제한
            data = {"stage": stage}

        if name == "delta":
            emitted = True

        await queue.put((name, data))
        
    async def produce():
        try:
            result = await execute(on_event)
            if not emitted:
                await queue.put((
                    "delta",
                    {"text": result["assistant_message"]["content"]}
                ))
            await queue.put((
                "done",
                build_success_response(result).model_dump(mode="json")
            ))

        except asyncio.CancelledError:
            raise
        except Exception as exc:
            if isinstance(exc, HTTPException) and exc.status_code < 500:
                logger.warning(
                    "Conversation SSE rejected: status=%s",
                    exc.status_code,
                )
            else:
                logger.error("Conversation SSE execution failed: error_type=%s", type(exc).__name__)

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
    async def run(_on_event):
        return await execute()

    async for item in stream_agent_response(run):
        yield item
