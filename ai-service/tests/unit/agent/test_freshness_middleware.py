"""공통 조회 근거 Middleware의 재판단과 제한 검증."""
import json
from types import SimpleNamespace

import pytest
from langchain.agents.middleware import ModelResponse
from langchain_core.messages import AIMessage, SystemMessage, ToolMessage

from app.agent.execution_limits import build_execution_middleware
from app.agent.freshness import build_freshness_middleware


class Request(SimpleNamespace):
    def override(self, **changes):
        return Request(**{**vars(self), **changes})


def request_with(*messages):
    return Request(
        messages=list(messages),
        tools=[SimpleNamespace(name=name) for name in (
            "get_my_work_orders", "get_available_slots", "search_parts",
        )],
        system_message=SystemMessage(content="기존 정책"),
        tool_choice=None,
    )


def success(name):
    return ToolMessage(
        name=name, tool_call_id="call-" + name,
        content=json.dumps({"ok": True, "toolName": name}),
    )


def tool_response():
    return ModelResponse(result=[AIMessage(content="", tool_calls=[{
        "name": "get_available_slots", "args": {"workOrderId": 27, "date": "2026-12-15"},
        "id": "call-slots",
    }])])


@pytest.mark.asyncio
async def test_incomplete_evidence_reconsiders_once_and_keeps_model_choice():
    execution = build_execution_middleware(model_limit=4, tool_limit=3)
    execution.model_calls = 1
    execution.tool_calls = 1
    middleware = build_freshness_middleware(
        [frozenset({"get_my_work_orders"}), frozenset({"get_available_slots"})],
        execution,
    )
    request = request_with(success("get_my_work_orders"))
    seen = []

    async def model(req):
        seen.append(req)
        return ModelResponse(result=[AIMessage(content="READY")]) if len(seen) == 1 else tool_response()

    async def handler(req):
        return await execution.awrap_model_call(req, model)

    result = await middleware.awrap_model_call(request, handler)
    assert result.result[0].tool_calls
    assert len(seen) == 2
    assert execution.model_calls == 3
    assert "get_available_slots" in seen[0].system_message.content
    assert seen[1].tool_choice == "auto"
    assert {tool.name for tool in seen[1].tools} == {"get_my_work_orders", "get_available_slots"}
    assert request.system_message.content == "기존 정책"


@pytest.mark.asyncio
@pytest.mark.parametrize("case", ["complete", "budget", "tool_budget", "error", "tool_call"])
async def test_does_not_retry_when_unnecessary_or_unsafe(case):
    execution = build_execution_middleware(model_limit=3, tool_limit=2)
    messages = []
    if case == "complete":
        messages.append(success("get_available_slots"))
    elif case == "budget":
        execution.model_calls = 1
    elif case == "tool_budget":
        execution.tool_calls = 2
    elif case == "error":
        messages.append(ToolMessage(
            name="get_available_slots", tool_call_id="failed",
            content="denied", status="error",
        ))
    middleware = build_freshness_middleware([frozenset({"get_available_slots"})], execution)
    seen = []

    async def model(req):
        seen.append(req)
        return tool_response() if case == "tool_call" else ModelResponse(result=[AIMessage(content="READY")])

    async def handler(req):
        return await execution.awrap_model_call(req, model)

    await middleware.awrap_model_call(request_with(*messages), handler)
    assert len(seen) == 1


@pytest.mark.asyncio
async def test_reconsideration_is_request_local_and_bounded():
    execution = build_execution_middleware(model_limit=8, tool_limit=5)
    middleware = build_freshness_middleware([frozenset({"get_available_slots"})], execution)
    calls = []

    async def model(req):
        calls.append(req)
        return ModelResponse(result=[AIMessage(content="READY")])

    async def handler(req):
        return await execution.awrap_model_call(req, model)

    await middleware.awrap_model_call(request_with(), handler)
    await middleware.awrap_model_call(request_with(), handler)
    assert len(calls) == 3
    assert execution.model_calls == 3
