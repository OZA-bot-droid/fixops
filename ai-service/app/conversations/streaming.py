"""SSE transport with live agent events and authoritative persisted completion."""
import asyncio
import anyio
import json
import logging
from collections.abc import AsyncIterator

from time import monotonic
from fastapi.encoders import jsonable_encoder
from fastapi import HTTPException
from psycopg_pool import PoolTimeout

from app.schemas.success import build_success_response
from app.core.exceptions import AIProviderUnavailableError


logger = logging.getLogger(__name__)
STREAM_CHUNK_SIZE = 32
STREAM_CHUNK_INTERVAL = 0.15

# PERSONAL 직원에게만 공개할 수 있는 고정 Tool 이름. 인자와 원본 결과는 전달하지 않는다.
_PUBLIC_STATUS_TOOLS = frozenset({
    "search_parts",
    "get_part_stock",
    "get_low_stock_parts",
    "search_assets",
    "get_asset_info",
    "search_facility_manuals",
    "list_facility_documents",
    "summarize_facility_documents",
})


def classify_stream_error(exc: Exception) -> dict:

    if isinstance(exc, PoolTimeout):
        return {
            "code": "DEPENDENCY_UNAVAILABLE",
            "retryable": True,
        }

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


async def stream_agent_response(
    execute,
    *,
    before_delivery=None,
    buffer_events=False,
    allow_verified_deltas=False,
) -> AsyncIterator[str]:
    """진행 상태 및 권한 검증이 완료된 답변 Chunk를 SSE로 전달"""

    if allow_verified_deltas and (
        not buffer_events or before_delivery is None
    ):
        raise ValueError("Verified streaming requires delivery authorization")

    queue = asyncio.Queue(maxsize=32)

    emitted = False
    final_ready = False

    answer_parts = []

    async def on_event(name, data):
        """Agent 내부 Event와 외부 SSE Event를 구분하여 처리"""

        nonlocal emitted
        nonlocal final_ready

        if buffer_events:

            # 최종 답변 생성 단계 진입
            if name == "final_ready":
                if allow_verified_deltas:
                    final_ready = True

                return

            # 권한 재검증 대상인 최종 답변 Token 수집
            if name == "verified_delta":

                if not allow_verified_deltas or not final_ready:
                    return

                if not isinstance(data, dict):
                    raise ValueError("Invalid delta event")

                text = data.get("text")

                if not isinstance(text, str):
                    raise ValueError("Invalid delta text")

                if not text:
                    return

                answer_parts.append(text)

                # 소비자가 시간 및 크기 기준으로 묶고 전달 직전 권한을 검증
                await queue.put(("verified_delta", {"text": text}))
                emitted = True

                return

            # 원본 Token 및 허용되지 않은 Event 차단
            if name != "status" or not isinstance(data, dict):
                return

            stage = data.get("stage")

            if stage not in (
                "generating",
                "tool_running",
                "generating_answer",
            ):
                return

            tool = data.get("tool")
            data = {"stage": stage}

            # 기존 Household/일반 사용자 Buffering에서는 단계 정보만 전달한다.
            if (
                allow_verified_deltas
                and stage == "tool_running"
                and isinstance(tool, str)
                and tool in _PUBLIC_STATUS_TOOLS
            ):
                data["tool"] = tool

        if name == "delta":
            emitted = True

        await queue.put((name, data))

    async def produce():
        try:
            result = await execute(on_event)
            content = result["assistant_message"]["content"]

            # Streaming 답변과 최종 저장 응답의 정합성 검증
            if answer_parts:

                if "".join(answer_parts) != content:
                    raise HTTPException(
                        status_code=403,
                        detail="Final answer changed",
                    )

            # Streaming을 수행하지 않은 경우 검증된 최종 답변 전달
            if not emitted:
                await queue.put((
                    "delta",
                    {"text": content},
                ))

            await queue.put((
                "done",
                build_success_response(result).model_dump(mode="json"),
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
                logger.error(
                    "Conversation SSE execution failed: error_type=%s",
                    type(exc).__name__,
                )

            await queue.put((
                "error",
                classify_stream_error(exc),
            ))

    yield event("status", {"stage": "generating"})

    task = asyncio.create_task(produce())

    # 다른 Event를 먼저 꺼낸 경우 순서를 유지하기 위해 다음 반복에서 처리
    deferred = None
    first_chunk = True
    started_at = monotonic()
    last_delivery = None

    try:
        while True:
            try:
                if deferred is not None:
                    name, data = deferred
                    deferred = None
                else:
                    name, data = await asyncio.wait_for(queue.get(), timeout=15)

            except TimeoutError:
                if before_delivery is not None:
                    try:
                        await before_delivery()

                    except Exception as exc:
                        yield event(
                            "error",
                            classify_stream_error(exc),
                        )
                        break

                yield ": heartbeat\n\n"
                continue

            if name == "verified_delta":
                parts = [data["text"]]
                size = len(parts[0])

                # 첫 번째 Token은 즉시 전달하고 이후에는 실제 시간 제한까지 수집
                if not first_chunk:
                    deadline = monotonic() + STREAM_CHUNK_INTERVAL

                    while size < STREAM_CHUNK_SIZE:
                        remaining = deadline - monotonic()

                        if remaining <= 0:
                            break

                        try:
                            next_name, next_data = await asyncio.wait_for(
                                queue.get(), timeout=remaining,
                            )
                        except TimeoutError:
                            break

                        if next_name != "verified_delta":
                            if next_name == "error":
                                # 실패가 확인되면 아직 전달하지 않은 Chunk 폐기
                                name, data = next_name, next_data
                            else:
                                deferred = (next_name, next_data)
                            break

                        parts.append(next_data["text"])
                        size += len(next_data["text"])

                if name != "error":
                    name = "delta"
                    data = {"text": "".join(parts)}

            # 각 SSE Chunk 및 최종 응답 전달 직전 현재 권한 재검증
            if before_delivery is not None and name != "error":
                try:
                    check_started = monotonic()
                    await before_delivery()
                    logger.debug(
                        "SSE delivery authorization: elapsed_ms=%.1f",
                        (monotonic() - check_started) * 1000,
                    )

                except Exception as exc:
                    yield event(
                        "error",
                        classify_stream_error(exc),
                    )
                    break

            if name == "delta":
                now = monotonic()
                logger.debug(
                    "SSE chunk delivery: elapsed_ms=%.1f",
                    (now - (last_delivery if last_delivery is not None else started_at)) * 1000,
                )
                last_delivery = now
                first_chunk = False

            yield event(name, data)

            if name in ("done", "error"):
                break

    finally:
        task.cancel()

        with anyio.CancelScope(shield=True):
            await asyncio.gather(
                task,
                return_exceptions=True,
            )


async def stream_saved_response(execute) -> AsyncIterator[str]:
    async def run(_on_event):
        return await execute()

    async for item in stream_agent_response(run):
        yield item
