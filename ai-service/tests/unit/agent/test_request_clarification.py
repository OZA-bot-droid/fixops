import json
from unittest.mock import AsyncMock, Mock

import pytest
from pydantic import ValidationError

from app.agent.request_scope import RequestDecision, classify_request_scope
from app.schemas.chat import ChatTurn

from datetime import datetime
from zoneinfo import ZoneInfo

@pytest.mark.parametrize("route,evidence", [
    ("LOOKUP", ["BOOKING_AVAILABILITY"]),
    ("DIRECT_ANSWER", []),
    ("OUT_OF_SCOPE", []),
    ("MUTATION_ONLY", []),
    ("IDENTITY", []),
    ("SCOPE_CHANGE", []),
])
def test_clarification_is_only_allowed_for_unclear(route, evidence):
    with pytest.raises(ValidationError):
        RequestDecision(
            route=route, required_evidence=evidence, clarification="어떤 정보가 필요하세요?",
        )


def test_unclear_cannot_require_lookup():
    with pytest.raises(ValidationError):
        RequestDecision(
            route="UNCLEAR", required_evidence=["BOOKING_AVAILABILITY"],
            clarification="어느 날짜를 확인할까요?",
        )


def test_clarification_minimizes_recognizable_sensitive_text():
    decision = RequestDecision(
        route="UNCLEAR", required_evidence=[],
        clarification="test@example.com 관련 정보를 확인할까요?",
    )
    assert decision.clarification == "[EMAIL] 관련 정보를 확인할까요?"


@pytest.mark.asyncio
async def test_classifier_uses_history_for_follow_up():
    decision = RequestDecision(
        route="LOOKUP", required_evidence=["BOOKING_AVAILABILITY"], clarification=None,
    )
    structured = Mock()
    structured.ainvoke = AsyncMock(return_value={"parsed": decision, "parsing_error": None})
    model = Mock()
    model.with_structured_output.return_value = structured
    history = [
        ChatTurn(role="user", content="작업지시의 방문 가능 시간을 확인하고 싶어."),
        ChatTurn(role="assistant", content="어떤 작업지시의 어느 날짜를 확인할까요?"),
        ChatTurn(role="user", content="작업지시 3번"),
        ChatTurn(role="assistant", content="방문 희망 날짜를 알려주시겠어요?"),
    ]

    result = await classify_request_scope(
        model=model, message="2026-12-14", history=history,
        model_name="gpt-4o", input_budget=24000,
    )

    assert result == decision
    model.with_structured_output.assert_called_once_with(
        RequestDecision, method="json_schema", strict=True, include_raw=True,
    )
    system, user = structured.ainvoke.call_args.args[0]
    assert "이미 확인한 정보는 다시 묻지 마세요" in system.content
    assert json.loads(user.content) == {
        "history": [
            {
                "role": "user",
                "content": "작업지시의 방문 가능 시간을 확인하고 싶어.",
            },
            {
                "role": "assistant",
                "content": "어떤 작업지시의 어느 날짜를 확인할까요?",
            },
            {
                "role": "user",
                "content": "작업지시 3번",
            },
            {
                "role": "assistant",
                "content": "방문 희망 날짜를 알려주시겠어요?",
            },
        ],
        "message": "2026-12-14",
        "today_kst": datetime.now(
            ZoneInfo("Asia/Seoul")
        ).date().isoformat(),
    }


def test_scope_change_cannot_require_lookup():
    with pytest.raises(ValidationError):
        RequestDecision(
            route="SCOPE_CHANGE", required_evidence=["WORKORDER_SEARCH"],
        )


def test_classifier_prompt_prioritizes_scope_boundary():
    from app.agent.request_scope import SCOPE_SYSTEM_MESSAGE

    assert "SCOPE_CHANGE를 우선" in SCOPE_SYSTEM_MESSAGE
    assert "조직·단지는 조회 조건으로 추가 질문하지 마세요" in SCOPE_SYSTEM_MESSAGE


def test_asset_classifier_prefers_visible_identifiers():
    from app.agent.request_scope import SCOPE_SYSTEM_MESSAGE

    assert "숫자로 된 설비 코드도 내부 ID와 구분" in SCOPE_SYSTEM_MESSAGE
    assert "화면에서 확인 가능한 설비명 또는 설비 코드를 질문" in SCOPE_SYSTEM_MESSAGE


@pytest.mark.asyncio
@pytest.mark.parametrize("role,tools,expected", [
    ("TECHNICIAN", ("get_my_work_orders",), "본인 배정 목록(WORKORDER_MY_SEARCH)"),
    ("ADMIN", ("search_work_orders",), "관리 범위의 작업지시 목록은 WORKORDER_SEARCH"),
])
async def test_classifier_receives_authenticated_role_and_tools(role, tools, expected):
    structured = Mock()
    structured.ainvoke = AsyncMock(return_value={
        "parsed": RequestDecision(route="UNCLEAR", required_evidence=[]),
        "parsing_error": None,
    })
    model = Mock()
    model.with_structured_output.return_value = structured
    await classify_request_scope(
        model=model, message="작업지시 목록", model_name="gpt-4o",
        input_budget=24000, role=role, available_tool_names=tools,
    )
    system, _ = structured.ainvoke.call_args.args[0]
    assert f"현재 인증된 역할: {role}" in system.content
    assert expected in system.content
    assert tools[0] in system.content

@pytest.mark.asyncio
async def test_standalone_classifier_instructs_contextual_fallback():
    structured = Mock()
    structured.ainvoke = AsyncMock(return_value={
        "parsed": RequestDecision(route="UNCLEAR", required_evidence=[]),
        "parsing_error": None,
    })
    model = Mock()
    model.with_structured_output.return_value = structured
    await classify_request_scope(
        model=model, message="2026-12-15", model_name="gpt-4o",
        input_budget=24000, standalone_only=True,
    )
    system, user = structured.ainvoke.call_args.args[0]
    assert "이전 대화가 필요하거나" in system.content
    assert "불확실하면 UNCLEAR로 분류하세요" in system.content
    assert json.loads(user.content)["history"] == []
