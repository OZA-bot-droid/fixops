"""Bounded process-local ownership of conversation producer tasks."""

import asyncio
import logging
import json
from contextlib import aclosing

from app.conversations.streaming import classify_stream_error, event

from fastapi import HTTPException

logger = logging.getLogger(__name__)


class StreamSession:
    """Bounded replay of SSE frames; each subscriber owns its own cursor."""

    def __init__(self, payload_hash, sources, *, role=None, question=None,
                 max_bytes=512 * 1024, max_events=4096):
        self.payload_hash = payload_hash
        self.sources = sources
        self.role = role
        # Validated user input stays only in this bounded, process-local session.
        self.question = question
        self.max_bytes = max_bytes
        self.max_events = max_events
        self.frames: list[str] = []
        self.size = 0
        self.changed = asyncio.Event()
        self.finished = False
        self.failure = None
        self.readers = 0

    def _notify(self):
        self.changed.set()
        self.changed = asyncio.Event()

    def fail(self, frame):
        self.frames.clear()
        self.size = 0
        self.failure = frame
        self.finished = True
        self._notify()

    def publish(self, frame):
        if frame.startswith(":"):
            return
        if frame.startswith("event: error\n"):
            self.fail(frame)
            return
        size = len(frame.encode("utf-8"))
        if self.size + size > self.max_bytes or len(self.frames) >= self.max_events:
            raise HTTPException(503, "AI stream buffer capacity exceeded")
        self.frames.append(frame)
        self.size += size
        if frame.startswith("event: done\n"):
            self.finished = True
        self._notify()

    async def subscribe(self, before_delivery, *, include_question=False):
        """Replay from the beginning, then follow live frames with fresh ACL checks."""
        if self.readers >= 4:
            yield event("error", classify_stream_error(HTTPException(503)))
            return
        self.readers += 1
        cursor = 0
        try:
            if include_question and self.question is not None and self.failure is None:
                try:
                    await before_delivery()
                except Exception as exc:
                    yield event("error", classify_stream_error(exc))
                    return
                if self.failure is None:
                    yield event("pending_user", {"content": self.question})
            while True:
                if self.failure is not None:
                    yield self.failure
                    return
                if cursor < len(self.frames):
                    frame = self.frames[cursor]
                    next_cursor = cursor + 1
                    # 이미 수신 가능한 연속 delta만 합친 후 현재 권한을 검증한다.
                    if frame.startswith("event: delta\n"):
                        parts = [json.loads(frame.split("\ndata: ", 1)[1])["text"]]
                        size = len(parts[0])
                        while next_cursor < len(self.frames) and size < 512:
                            following = self.frames[next_cursor]
                            if not following.startswith("event: delta\n"):
                                break
                            chunk = json.loads(following.split("\ndata: ", 1)[1])["text"]
                            parts.append(chunk)
                            size += len(chunk)
                            next_cursor += 1
                        if len(parts) > 1:
                            frame = event("delta", {"text": "".join(parts)})
                    try:
                        await before_delivery()
                    except Exception as exc:
                        yield event("error", classify_stream_error(exc))
                        return
                    # Producer can invalidate buffered data while authorization awaits.
                    if self.failure is not None:
                        yield self.failure
                        return
                    cursor = next_cursor
                    yield frame
                    if frame.startswith("event: done\n"):
                        return
                    continue
                if self.finished:
                    return
                changed = self.changed
                try:
                    await asyncio.wait_for(changed.wait(), timeout=15)
                except TimeoutError:
                    try:
                        await before_delivery()
                    except Exception as exc:
                        yield event("error", classify_stream_error(exc))
                        return
                    if self.failure is None:
                        yield ": heartbeat\n\n"
        finally:
            self.readers -= 1


class DetachedStreamTasks:
    """SSE 연결과 독립적인 Task의 참조 및 종료를 관리한다.

    단일 프로세스에서만 유효하다. 답변의 정본은 기존 DB 저장 결과이다.
    """

    def __init__(self, max_tasks: int = 32):
        self.max_tasks = max_tasks
        self._tasks: set[asyncio.Task] = set()
        self._closing = False
        self._sessions = {}

    def get_session(self, key):
        return self._sessions.get(key)

    def start_session(self, key, payload_hash, sources, stream_factory, *, role=None, question=None):
        existing = self.get_session(key)
        if existing is not None:
            if existing.role != role:
                raise HTTPException(403, "Chat stream role changed")
            if existing.payload_hash != payload_hash:
                raise HTTPException(409, "IDEMPOTENCY_KEY_REUSE")
            return existing

        session = StreamSession(payload_hash, sources, role=role, question=question)

        async def run():
            try:
                async with asyncio.timeout(180):
                    async with aclosing(stream_factory()) as stream:
                        async for frame in stream:
                            session.publish(frame)
                if not session.finished:
                    session.fail(event("error", classify_stream_error(HTTPException(503))))
            except asyncio.CancelledError:
                session.fail(event("error", classify_stream_error(HTTPException(503))))
                raise
            except TimeoutError:
                session.fail(event("error", classify_stream_error(HTTPException(504))))
            except Exception as exc:
                session.fail(event("error", classify_stream_error(exc)))
            finally:
                # Completed results live in PostgreSQL, not in a long-lived memory cache.
                if self._sessions.get(key) is session:
                    del self._sessions[key]

        self.start(run)
        self._sessions[key] = session
        return session

    def start(self, factory) -> asyncio.Task:
        # 검사와 등록 사이에 await가 없으므로 동일 event loop에서 원자적으로 제한한다.
        if self._closing or len(self._tasks) >= self.max_tasks:
            raise HTTPException(503, "AI stream capacity unavailable")

        task = asyncio.create_task(factory())
        self._tasks.add(task)
        task.add_done_callback(self._finished)
        return task

    def _finished(self, task: asyncio.Task) -> None:
        self._tasks.discard(task)
        if not task.cancelled():
            error = task.exception()
            if error is not None:
                logger.error("Detached stream failed: error_type=%s", type(error).__name__)

    async def shutdown(self) -> None:
        self._closing = True
        try:
            tasks = tuple(self._tasks)
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
        finally:
            self._tasks.clear()
            self._sessions.clear()
            self._closing = False


detached_stream_tasks = DetachedStreamTasks()
