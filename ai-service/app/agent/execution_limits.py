"""Request-local execution limits; no credentials or tool arguments in logs."""
import logging
from time import monotonic

from fastapi import HTTPException
from langchain.agents.middleware import AgentMiddleware, ModelResponse
from langchain_core.messages import AIMessage

from app.observability.spans import operation_span

logger = logging.getLogger(__name__)


def build_execution_middleware(*, model_limit: int, tool_limit: int):
    class ExecutionMiddleware(AgentMiddleware):
        def __init__(self):
            self.model_calls = 0
            self.tool_calls = 0
            self.batch_skipped = False

        def can_retry_with_tool(self) -> bool:
            """재판단과 그 Tool 결과를 처리할 모델 호출 여유가 있는지 확인."""

            return (
                not self.batch_skipped
                and self.model_calls + 2 <= model_limit
                and self.tool_calls < tool_limit
            )

        async def awrap_model_call(self, request, handler):
            if self.model_calls >= model_limit:
                raise HTTPException(503, "AI 모델 호출 제한을 초과했습니다.")

            self.model_calls += 1
            with operation_span("ai.model.invoke"):
                response = await handler(request)

            # Reject the entire proposed batch before LangGraph dispatches any tool.
            # Keep the per-tool guard as a fallback for other execution paths.
            if isinstance(response, ModelResponse):
                proposed = sum(
                    len(getattr(message, "tool_calls", None) or [])
                    for message in response.result
                )

                remaining = tool_limit - self.tool_calls
                if proposed > remaining or (proposed and self.model_calls >= model_limit):
                    self.batch_skipped = True
                    logger.warning(
                        "[AI AGENT] Tool batch skipped: proposed=%d remaining=%d model_calls=%d",
                        proposed, remaining, self.model_calls,
                    )
                    return ModelResponse(result=[AIMessage(content=(
                        "이번 요청의 조회 범위가 너무 넓어 필요한 정보를 모두 확인하지 못했습니다. "
                        "조회 대상을 나누어 다시 요청해 주세요."
                    ))])

            return response

        async def awrap_tool_call(self, request, handler):
            # No await between checking and incrementing: parallel tools share this budget.
            if self.tool_calls >= tool_limit:
                raise HTTPException(503, "AI 도구 호출 제한을 초과했습니다.")

            self.tool_calls += 1
            call_number = self.tool_calls
            started = monotonic()

            try:
                with operation_span("ai.tool.execute"):
                    return await handler(request)
            finally:
                logger.info(
                    "[AI TOOL] name=%s calls=%d elapsed_ms=%.1f",
                    request.tool_call.get("name", "unknown"),
                    call_number, (monotonic() - started) * 1000,
                )

    return ExecutionMiddleware()
