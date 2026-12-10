from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock

import httpx
import pytest
from fastapi import HTTPException
from openai import (
    APITimeoutError,
    InternalServerError,
)

from app.agent import orchestrator, service
from app.core.exceptions import AIProviderUnavailableError
from app.schemas.auth import VerifiedUserContext
from app.agent.request_scope import RequestDecision


def make_user():
    """테스트용 인증 사용자."""

    return VerifiedUserContext(
        member_id=10,
        organization_id=1,
        role="ADMIN",
    )


def setup_agent(monkeypatch, side_effect=None, result=None):
    """LLM 및 MCP 없이 Agent 실행 환경을 구성한다."""

    settings = SimpleNamespace(
        agent_timeout_seconds=60,
        agent_recursion_limit=16,
        agent_model_call_limit=6,
        agent_tool_call_limit=10,
        openai_model="gpt-4o",
        agent_input_token_budget=24000,
        mcp_tools_enabled=False,
        mcp_allowed_tools="",
    )

    monkeypatch.setattr(
        orchestrator,
        "get_settings",
        Mock(return_value=settings),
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
        Mock(return_value=Mock()),
    )

    agent = Mock()
    agent.ainvoke = AsyncMock(
        side_effect=side_effect,
        return_value=result,
    )

    monkeypatch.setattr(
        orchestrator,
        "create_agent",
        Mock(return_value=agent),
    )

    return agent


@pytest.mark.asyncio
async def test_agent_timeout_returns_504(monkeypatch):
    """Agent 실행 제한 시간이 초과되면 504를 반환한다."""

    agent = setup_agent(
        monkeypatch,
        side_effect=TimeoutError("Agent timed out"),
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            make_user(),
        )

    assert exc.value.status_code == 504
    assert exc.value.detail == "AI 응답 시간이 초과되었습니다."
    agent.ainvoke.assert_awaited_once()


@pytest.mark.asyncio
async def test_failed_tool_returns_503(monkeypatch):
    """Tool 실패 결과를 정상 AI 답변으로 처리하지 않는다."""

    result = {
        "messages": [
            SimpleNamespace(
                type="tool",
                name="search_facility_manuals",
                status="error",
                text="Internal tool error",
            ),
        ]
    }

    setup_agent(
        monkeypatch,
        result=result,
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 매뉴얼 검색",
            make_user(),
        )

    assert exc.value.status_code == 503
    assert "Internal tool error" not in exc.value.detail


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "error_type",
    [APITimeoutError, InternalServerError],
)
async def test_openai_failure_maps_to_provider_error(
    monkeypatch,
    error_type,
):
    """OpenAI 장애를 공통 AI Provider 예외로 변환한다."""

    request = httpx.Request(
        "POST",
        "https://api.openai.com/v1/responses",
    )

    if error_type is APITimeoutError:
        error = APITimeoutError(request=request)
    else:
        response = httpx.Response(
            status_code=500,
            request=request,
        )
        error = InternalServerError(
            "Provider internal failure",
            response=response,
            body=None,
        )

    mocked_agent = AsyncMock(side_effect=error)

    monkeypatch.setattr(
        service,
        "run_agent",
        mocked_agent,
    )

    with pytest.raises(AIProviderUnavailableError):
        await service.run_chat(
            "펌프 점검",
            make_user(),
        )

    mocked_agent.assert_awaited_once()
