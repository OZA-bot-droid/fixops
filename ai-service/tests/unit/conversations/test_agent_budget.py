from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException
from langchain_core.messages import HumanMessage, ToolMessage

from app.agent.token_budget import build_budget_middleware, estimate_input_tokens
from app.conversations.text_limits import bounded_excerpt


@pytest.mark.asyncio
async def test_budget_blocks_large_tool_result_before_model_call():
    middleware = build_budget_middleware(model_name="gpt-4o", input_budget=100)
    request = SimpleNamespace(messages=[ToolMessage(content="pump " * 500,
                                                    tool_call_id="call")],
                              tools=[], system_message=None)
    handler = AsyncMock()
    with pytest.raises(HTTPException) as exc:
        await middleware.awrap_model_call(request, handler)
    assert exc.value.status_code == 503
    handler.assert_not_awaited()


@pytest.mark.asyncio
async def test_budget_allows_small_request():
    middleware = build_budget_middleware(model_name="gpt-4o", input_budget=1000)
    request = SimpleNamespace(messages=[HumanMessage(content="pump")],
                              tools=[], system_message=None)
    handler = AsyncMock(return_value="result")
    assert await middleware.awrap_model_call(request, handler) == "result"
    handler.assert_awaited_once_with(request)


def test_tool_schema_counts_towards_budget():
    assert estimate_input_tokens([], [{"description": "pump " * 100}], None, "gpt-4o") > estimate_input_tokens([], [], None, "gpt-4o")


def test_excerpt_prefers_sentence_boundary():
    assert bounded_excerpt("Pump is ready. Next inspection tomorrow.", 25) == "Pump is ready.…"
    assert bounded_excerpt("short", 10) == "short"
