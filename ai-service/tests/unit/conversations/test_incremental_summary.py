"""Regression tests for incremental summary orchestration."""
import json
from contextlib import nullcontext
from types import SimpleNamespace
from unittest.mock import MagicMock, Mock
from uuid import uuid4

import pytest
from langchain_core.messages import AIMessage

from app.conversations import incremental_summary as summary
from app.conversations.history import count_history_tokens


@pytest.fixture
def context(monkeypatch):
    connection = MagicMock()
    cursor = connection.cursor.return_value.__enter__.return_value
    cursor.fetchall.return_value = []
    repository = Mock()
    repository.get_summary.return_value = None
    repository.save_summary.return_value = True
    repository.delete_summary.return_value = True
    llm = Mock()
    llm.invoke.return_value = AIMessage(
        content="Pump inspection completed.",
        response_metadata={"finish_reason": "stop"},
    )
    monkeypatch.setattr(summary, "connect_database", lambda: nullcontext(connection))
    monkeypatch.setattr(summary, "repo", repository)
    monkeypatch.setattr(summary, "get_llm", lambda: llm)
    monkeypatch.setattr(summary, "get_allowed_document_ids", lambda *args, **kwargs: set())
    scope = {"conversation_id": uuid4(), "member_id": 1, "organization_id": 2,
                 "complex_id": 3, "role": "TECHNICIAN", "before_sequence": 21,
                 "token_budget": 1000, "model_name": "gpt-4o"}
    return SimpleNamespace(connection=connection, cursor=cursor, repo=repository,
                           llm=llm, scope=scope)


GENERATION = uuid4()


def state(sequence=2, sources=None, version=1):
    return {"summary": "Pump inspection completed.", "summarized_until_seq": sequence,
                "sources": [] if sources is None else sources, "version": version, "generation": GENERATION}


def pair(sequence=1, sources=None):
    return [
        {"role": "user", "content": "Inspect pump", "sequence_number": sequence, "sources": []},
        {"role": "assistant", "content": "Inspection completed", "sequence_number": sequence + 1,
             "sources": [] if sources is None else sources},
    ]


def test_creates_summary_and_returns_checkpoint(context):
    context.cursor.fetchall.return_value = pair()
    context.repo.get_summary.side_effect = [None, state()]
    turns, sources, checkpoint = summary.load_or_refresh_summary(**context.scope)
    assert [turn.role for turn in turns] == ["user", "assistant"]
    assert turns[-1].content == state()["summary"]
    assert sources == []
    assert checkpoint == 2
    saved = context.repo.save_summary.call_args.kwargs
    assert saved["expected_version"] == 0
    assert saved["summarized_until_seq"] == 2
    assert saved["conversation_id"] == context.scope["conversation_id"]
    assert count_history_tokens(turns, model_name="gpt-4o") <= 1000
    payload = json.loads(
        context.llm.invoke.call_args.args[0][-1].content
    )
    assert payload["previous_summary"] == ""


def test_reuses_summary_without_llm_when_no_new_messages(context):
    context.repo.get_summary.return_value = state()
    turns, _, checkpoint = summary.load_or_refresh_summary(**context.scope)
    assert turns[-1].content == state()["summary"]
    assert checkpoint == 2
    assert context.cursor.execute.call_args.args[1][-2:] == (2, 21)
    context.llm.invoke.assert_not_called()
    context.repo.save_summary.assert_not_called()


def test_refreshes_only_after_checkpoint(context):
    context.repo.get_summary.side_effect = [state(), state(4, version=2)]
    context.cursor.fetchall.return_value = pair(3)
    _, _, checkpoint = summary.load_or_refresh_summary(**context.scope)
    assert checkpoint == 4
    assert context.cursor.execute.call_args.args[1][-2:] == (2, 21)
    payload = json.loads(context.llm.invoke.call_args.args[0][-1].content)
    assert payload["previous_summary"] == state()["summary"]
    assert len(payload["messages"]) == 2
    saved = context.repo.save_summary.call_args.kwargs
    assert saved["expected_version"] == 1
    assert saved["expected_generation"] == GENERATION
    assert saved["summarized_until_seq"] == 4


def test_revoked_summary_is_deleted_and_not_returned(context):
    source = {"document_id": 7, "filename": "manual.pdf", "page_number": 1}
    context.repo.get_summary.side_effect = [state(sources=[source]), None]
    context.cursor.fetchall.return_value = pair(sources=[source])
    assert summary.load_or_refresh_summary(**context.scope) == ([], [], 0)
    assert context.repo.delete_summary.call_args.kwargs["expected_version"] == 1
    assert context.repo.delete_summary.call_args.kwargs["expected_generation"] == GENERATION
    context.llm.invoke.assert_not_called()
    context.repo.save_summary.assert_not_called()


def test_summary_over_budget_is_not_returned(context):
    context.repo.get_summary.return_value = state()
    context.scope["token_budget"] = 1
    assert summary.load_or_refresh_summary(**context.scope) == ([], [], 0)
    context.llm.invoke.assert_not_called()


def test_failed_optimistic_write_returns_persisted_winner(context):
    context.repo.get_summary.side_effect = [state(), state(6, version=2)]
    context.cursor.fetchall.return_value = pair(3)
    context.repo.save_summary.return_value = False
    _, _, checkpoint = summary.load_or_refresh_summary(**context.scope)
    assert checkpoint == 6
    assert context.repo.save_summary.call_args.kwargs["expected_version"] == 1


def test_scans_past_fully_revoked_batch(context):
    source = {"document_id": 7, "filename": "manual.pdf", "page_number": 1}
    denied = [item for seq in range(1, 21, 2)
              for item in pair(seq, sources=[source])]
    context.scope["before_sequence"] = 43
    context.cursor.fetchall.side_effect = [denied, pair(21)]
    context.repo.get_summary.side_effect = [None, state(22)]
    _, sources, checkpoint = summary.load_or_refresh_summary(**context.scope)
    assert checkpoint == 22
    assert sources == []
    assert context.cursor.execute.call_args_list[1].args[1][-2:] == (20, 43)
    payload = json.loads(context.llm.invoke.call_args.args[0][-1].content)
    assert len(payload["messages"]) == 2
    assert context.repo.save_summary.call_args.kwargs["summarized_until_seq"] == 22


def test_all_revoked_batches_do_not_create_summary(context):
    source = {"document_id": 7, "filename": "manual.pdf", "page_number": 1}
    denied = [item for seq in range(1, 21, 2)
              for item in pair(seq, sources=[source])]
    context.scope["before_sequence"] = 43
    context.cursor.fetchall.side_effect = [denied, pair(21, sources=[source])]
    assert summary.load_or_refresh_summary(**context.scope) == ([], [], 0)
    context.llm.invoke.assert_not_called()
    context.repo.save_summary.assert_not_called()


def test_over_budget_generated_summary_is_not_saved(context):
    context.cursor.fetchall.return_value = pair()
    context.scope["token_budget"] = 100
    context.llm.invoke.return_value = AIMessage(
        content="pump " * 300,
        response_metadata={"finish_reason": "stop"},
    )
    assert summary.load_or_refresh_summary(**context.scope) == ([], [], 0)
    context.repo.save_summary.assert_not_called()


@pytest.mark.parametrize(
    "finish_reason",
    ["length", "content_filter"],
)
def test_incomplete_summary_is_not_saved(
    context,
    finish_reason,
):
    """비정상 종료된 최초 요약을 저장하지 않는지 검증한다."""
    context.cursor.fetchall.return_value = pair()

    context.llm.invoke.return_value = AIMessage(
        content="Incomplete pump inspection summary.",
        response_metadata={
            "finish_reason": finish_reason,
        },
    )

    assert summary.load_or_refresh_summary(
        **context.scope
    ) == ([], [], 0)

    context.llm.invoke.assert_called_once()
    context.repo.save_summary.assert_not_called()


@pytest.mark.parametrize(
    "finish_reason",
    ["length", "content_filter"],
)
def test_incomplete_summary_preserves_checkpoint(
    context,
    finish_reason,
):
    """증분 요약 실패 시 기존 요약과 Checkpoint를 유지하는지 검증한다."""
    context.repo.get_summary.return_value = state()
    context.cursor.fetchall.return_value = pair(3)

    context.llm.invoke.return_value = AIMessage(
        content="Incomplete updated summary.",
        response_metadata={
            "finish_reason": finish_reason,
        },
    )

    turns, sources, checkpoint = (
        summary.load_or_refresh_summary(**context.scope)
    )

    assert turns[-1].content == state()["summary"]
    assert sources == []
    assert checkpoint == 2

    context.llm.invoke.assert_called_once()
    context.repo.save_summary.assert_not_called()
    context.repo.delete_summary.assert_not_called()
