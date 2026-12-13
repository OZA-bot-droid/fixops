import json

import pytest
from langchain_core.messages import ToolMessage

from app.agent.freshness import required_tool_groups, successful_tools
from app.agent.orchestrator import build_identity_answer, build_system_message
from app.agent.request_scope import RequestDecision
from app.schemas.auth import VerifiedUserContext


@pytest.mark.parametrize("evidence,name", [
    ("WORKORDER_SEARCH", "search_work_orders"),
    ("WORKORDER_MY_SEARCH", "get_my_work_orders"),
    ("WORKORDER_DETAIL", "get_work_order"),
    ("BOOKING_AVAILABILITY", "get_available_slots"),
])
def test_new_lookup_evidence_requires_success(evidence, name):
    decision = RequestDecision(route="LOOKUP", required_evidence=[evidence])
    assert required_tool_groups(decision) == [frozenset({name})]
    success = ToolMessage(name=name, tool_call_id="1",
                          content=json.dumps({"ok": True, "toolName": name}))
    failure = ToolMessage(name=name, tool_call_id="2",
                          content=json.dumps({"ok": False, "toolName": name}))
    mismatch = ToolMessage(name=name, tool_call_id="3",
                           content=json.dumps({"ok": True, "toolName": "search_parts"}))
    assert successful_tools([success]) == {name}
    assert successful_tools([failure, mismatch]) == set()


def test_booking_and_workorder_evidence_are_independent():
    decision = RequestDecision(route="LOOKUP", required_evidence=[
        "WORKORDER_DETAIL", "BOOKING_AVAILABILITY",
    ])
    assert required_tool_groups(decision) == [
        frozenset({"get_work_order"}), frozenset({"get_available_slots"}),
    ]


def test_identity_reflects_actual_tool_catalog():
    answer = build_identity_answer({"get_my_work_orders", "get_work_order", "get_available_slots"})
    assert "본인에게 배정된 작업지시 조회" in answer
    assert "방문 가능 시간 조회" in answer
    assert "현재 조직·단지의 작업지시 검색" not in answer


def test_booking_prompt_preserves_read_only_policy():
    user = VerifiedUserContext(member_id=1, organization_id=2, role="ADMIN")
    prompt = build_system_message(user=user, available_tool_names={"get_available_slots"})["content"]
    assert "확인된 작업지시 ID와 YYYY-MM-DD" in prompt
    assert "예약 확정이나 실제 예약 내역이 아닙니다" in prompt
