"""Regression tests for history passed to the conversation agent."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import pytest

from app.conversations import service
from app.conversations.history import count_history_tokens
from app.schemas.chat import ChatTurn
from app.schemas.auth import VerifiedUserContext


def pair(sequence, text):
    return [
        dict(role="user", content=text, sequence_number=sequence, sources=[]),
        dict(role="assistant", content="answer", sequence_number=sequence + 1, sources=[]),
    ]


@pytest.fixture
def context(monkeypatch):
    recent = pair(81, "pump " * 450) + pair(83, "valve " * 450)
    mocks = {
        "_load_conversation_context": Mock(return_value=(
            {"complex_id": 3, "next_message_seq": 101}, recent)),
        "get_settings": Mock(return_value=SimpleNamespace(
            agent_history_token_budget=1000, openai_model="gpt-4o")),
        "claim_request": Mock(return_value=(uuid4(), None)),
        "load_or_refresh_summary": Mock(return_value=([], [], 0)),
        "_load_older_history": Mock(return_value=[]),
        "_load_summary_history": Mock(return_value=[]),
        "create_document_tools": Mock(return_value=[]),
        "create_inventory_tools": Mock(return_value=[]),
        "create_workorder_tools": Mock(return_value=[]),
        "create_booking_tools": Mock(return_value=[]),
        "run_chat": AsyncMock(return_value="answer"),
        "_save_conversation_messages": Mock(return_value=({}, {})),
        "_sanitize_response": Mock(side_effect=lambda response, **kwargs: response),
        "release_request": Mock(),
        "_recheck_chat_permission": AsyncMock(),
        "effective_document_role": AsyncMock(
            return_value="TECHNICIAN",
        ),
        "effective_inventory_access": AsyncMock(
            return_value=True,
        ),
        "effective_asset_access": AsyncMock(
            return_value=True,
        ),
        "create_asset_tools": Mock(return_value=[]),
    }
    for name, mock in mocks.items():
        monkeypatch.setattr(service, name, mock)
    args = dict(conversation_id=uuid4(), request_key=uuid4(), access_token="test",
                body=SimpleNamespace(message="pump", top_k=3),
                user=VerifiedUserContext(member_id=1, organization_id=2, role="TECHNICIAN"))
    return SimpleNamespace(mocks=mocks, args=args)


@pytest.mark.asyncio
async def test_search_can_recover_original_messages_before_summary_checkpoint(context):
    turns = [ChatTurn(role="user", content="summary reference"),
             ChatTurn(role="assistant", content="previous inspection")]
    context.mocks["load_or_refresh_summary"].return_value = (turns, [], 60)
    await service.send_conversation_message(**context.args)
    search = context.mocks["_load_older_history"].call_args.kwargs
    assert search["after_sequence"] == 0
    assert search["before_sequence"] == 81
    context.mocks["_load_summary_history"].assert_not_called()
    history = context.mocks["run_chat"].call_args.args[2]
    assert history[:2] == turns
    assert count_history_tokens(history, model_name="gpt-4o") <= 1000


@pytest.mark.asyncio
async def test_extractive_fallback_excludes_selected_search_pair(context, monkeypatch):
    selected = pair(61, "matched pump")
    other = pair(63, "other valve")
    context.mocks["load_or_refresh_summary"].side_effect = RuntimeError("summary unavailable")
    context.mocks["_load_older_history"].return_value = selected
    context.mocks["_load_summary_history"].return_value = selected + other
    builder = Mock(wraps=service.build_older_summary_with_messages)
    monkeypatch.setattr(service, "build_older_summary_with_messages", builder)
    await service.send_conversation_message(**context.args)
    assert builder.call_args.args[0] == other
    assert context.mocks["_load_older_history"].call_args.kwargs["after_sequence"] == 0
    history = context.mocks["run_chat"].call_args.args[2]
    assert sum(turn.content == "matched pump" for turn in history) == 1
    assert count_history_tokens(history, model_name="gpt-4o") <= 1000


@pytest.mark.asyncio
async def test_unused_long_term_budget_returns_to_recent_history(context):
    await service.send_conversation_message(**context.args)
    history = context.mocks["run_chat"].call_args.args[2]
    assert len(history) == 4
    tokens = count_history_tokens(history, model_name="gpt-4o")
    assert 550 < tokens <= 1000

@pytest.mark.asyncio
async def test_standalone_answer_saves_only_new_sources(context, monkeypatch):
    from app.conversations.access import mask_inaccessible_messages, INVENTORY_READ

    prior = pair(81, "문서 요약")
    prior[1]["sources"] = [
        {"document_id": 12, "filename": "manual.pdf", "page_number": 1},
    ]
    context.mocks["_load_conversation_context"].return_value = (
        {"complex_id": 3, "next_message_seq": 83}, prior,
    )
    for name in ("require_document_acl", "require_document_sources",
                 "require_inventory_sources"):
        monkeypatch.setattr(service, name, AsyncMock())

    async def run_chat(message, user, history, **kwargs):
        assert history
        sources = context.mocks["create_document_tools"].call_args.kwargs["sources"]
        assert sources == [{"kind": "access_dependencies", "ids": [12]}]
        kwargs["on_history_discarded"]()
        assert sources == []
        sources.append({"kind": "inventory_read"})
        return "현재 재고 37개"

    context.mocks["run_chat"].side_effect = run_chat
    await service.send_conversation_message(**context.args)
    saved_sources = context.mocks["_save_conversation_messages"].call_args.kwargs["sources"]
    assert saved_sources == [{"kind": "inventory_read"}]
    masked = mask_inaccessible_messages(
        [prior[1], {"role": "assistant", "content": "현재 재고 37개", "sources": saved_sources}],
        {INVENTORY_READ},
    )
    from app.conversations.access import REVOKED_MESSAGE
    assert masked[0]["content"] == REVOKED_MESSAGE
    assert masked[1]["content"] == "현재 재고 37개"


@pytest.mark.asyncio
async def test_unused_summary_does_not_inherit_document_dependencies(context):
    """전달하지 않는 요약의 출처 때문에 신규 응답이 제한되지 않아야 한다."""
    context.mocks["_load_conversation_context"].return_value = (
        {"complex_id": 3, "next_message_seq": 101}, [],
    )
    context.mocks["load_or_refresh_summary"].return_value = (
        [], [{"kind": "access_dependencies", "ids": [12]}], 0,
    )
    await service.send_conversation_message(**context.args)

    assert context.mocks["run_chat"].call_args.args[2] == []
    assert context.mocks["_save_conversation_messages"].call_args.kwargs["sources"] == []


@pytest.mark.asyncio
async def test_new_identity_after_document_revocation_has_no_dependencies(context):
    """삭제된 문서의 이력은 제외하되 새 답변은 독립적으로 저장한다."""
    from app.conversations.access import (
        filter_history_messages, mask_inaccessible_messages, REVOKED_MESSAGE,
    )

    prior = pair(81, "문서 요약")
    prior[1]["sources"] = [
        {"document_id": 12, "filename": "manual.pdf", "page_number": 1},
    ]
    filtered = filter_history_messages(prior, set())
    assert filtered == []
    context.mocks["_load_conversation_context"].return_value = (
        {"complex_id": 3, "next_message_seq": 83}, filtered,
    )
    context.args["body"].message = "너는 어떤 기능을 사용할 수 있어?"
    answer = "FixOps AI Assistant입니다."
    context.mocks["run_chat"].return_value = answer
    await service.send_conversation_message(**context.args)

    assert context.mocks["run_chat"].call_args.args[2] == []
    saved = context.mocks["_save_conversation_messages"].call_args.kwargs
    assert saved["sources"] == []
    visible = mask_inaccessible_messages(
        [prior[1], {"role": "assistant", "content": saved["answer"], "sources": saved["sources"]}],
        set(),
    )
    assert visible[0]["content"] == REVOKED_MESSAGE
    assert visible[1]["content"] == answer
