"""Conservative per-model-call input budget; never truncate tool payloads."""
import json
import logging

from fastapi import HTTPException
from langchain.agents.middleware import AgentMiddleware

from app.conversations.history import _get_token_encoding

logger = logging.getLogger(__name__)

def estimate_input_tokens(messages, tools, system_message, model_name):
    encoding = _get_token_encoding(model_name)
    def count(value):
        return len(
            encoding.encode(
                json.dumps(
                    value,
                    ensure_ascii=False,
                    default=str,
                ),
                disallowed_special=(),
            )
        )

    total = 32
    for message in [system_message, *messages]:
        if message is not None:
            total += count(
                message.model_dump(mode="json", exclude_none=True)
                           if hasattr(message, "model_dump") else message
            ) + 8

    for tool in tools:
        if isinstance(tool, dict):
            schema = tool

        else:
            schema = {
                "name": tool.name,
                "description": tool.description,
                "parameters": tool.tool_call_schema.model_json_schema()
                    if not isinstance(tool.tool_call_schema, dict)
                    else tool.tool_call_schema
            }
        total += count(schema) + 8

    return total


def build_budget_middleware(*, model_name, input_budget):
    class InputBudgetMiddleware(AgentMiddleware):
        async def awrap_model_call(self, request, handler):
            estimated = estimate_input_tokens(
                request.messages,
                request.tools,
                request.system_message,
                model_name,
            )

            logger.info(
                "[AI BUDGET] estimated_input_tokens=%d budget=%d",
                estimated,
                input_budget,
            )

            if estimated > input_budget:
                logger.warning(
                    "[AI BUDGET] Input budget exceeded: estimated=%d budget=%d",
                    estimated,
                    input_budget,
                )

                raise HTTPException(
                    status_code=503,
                    detail="AI 입력 토큰 예산을 초과했습니다.",
                )

            return await handler(request)

    return InputBudgetMiddleware()
