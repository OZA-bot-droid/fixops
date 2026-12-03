"""SSE transport for existing saved and ACL-sanitized conversation responses.

This intentionally streams only AFTER run_chat, persistence, and final ACL masking.
It does not expose unverified LLM tokens or tool output.
"""
import asyncio
import json
import logging
import re
from collections.abc import Awaitable, Callable, AsyncIterator

from fastapi.encoders import jsonable_encoder

logger = logging.getLogger(__name__)


def event(name: str, data: dict) -> str:
    return f"event: {name}\ndata: {json.dumps(jsonable_encoder(data), ensure_ascii=False)}\n\n"


async def stream_saved_response(
    execute: Callable[[], Awaitable[dict]],
) -> AsyncIterator[str]:
    yield event("status", {"stage": "generating"})
    try:
        # Existing idempotency, DB transaction and ACL checks remain authoritative.
        result = await execute()
        answer = result["assistant_message"]["content"]
        for chunk in re.findall(r"\S+\s*|\s+", answer):
            yield event("delta", {"text": chunk})
            # Give the HTTP consumer a chance to render each chunk.
            await asyncio.sleep(0.02)
        yield event("done", {"result": result})
    except asyncio.CancelledError:
        raise
    except Exception:
        logger.exception("Conversation SSE execution failed")
        yield event("error", {"code": "CHAT_STREAM_FAILED", "retryable": False})
