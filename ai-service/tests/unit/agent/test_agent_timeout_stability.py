"""Agent 실행 시간 제한 회귀 테스트."""

import asyncio
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock

import pytest
from fastapi import HTTPException

from app.agent import orchestrator
from app.schemas.auth import VerifiedUserContext
from app.agent.request_scope import RequestDecision


@pytest.mark.asyncio
async def test_agent_timeout_returns_504(monkeypatch):
    """Agent가 제한 시간을 초과하면 HTTP 504를 반환한다."""

    # 실제 모델 호출 대신 종료되지 않는 Agent 구성
    class SlowAgent:
        async def ainvoke(self, payload, config):
            await asyncio.sleep(1)
            return {"messages": []}

    monkeypatch.setattr(
        orchestrator,
        "get_settings",
        lambda: SimpleNamespace(
            agent_timeout_seconds=0.01,
            agent_recursion_limit=16,
            agent_model_call_limit=6,
            agent_tool_call_limit=10,
            openai_model="gpt-4o",
            agent_input_token_budget=24000,
            mcp_tools_enabled=False,
            mcp_allowed_tools="",
        ),
    )

    # 요청 분류는 별도 테스트 대상이므로 실제 LLM 호출 없이 Agent 실행 단계에 진입
    monkeypatch.setattr(
        orchestrator,
        "classify_request_scope",
        AsyncMock(return_value=RequestDecision(
            route="DIRECT_ANSWER", required_evidence=[],
        )),
    )

    monkeypatch.setattr(
        orchestrator,
        "get_llm",
        Mock(return_value=object()),
    )

    monkeypatch.setattr(
        orchestrator,
        "create_agent",
        Mock(return_value=SlowAgent()),
    )

    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role="TECHNICIAN",
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            user,
        )

    assert exc.value.status_code == 504
    assert exc.value.detail == (
        "AI 응답 시간이 초과되었습니다."
    )
