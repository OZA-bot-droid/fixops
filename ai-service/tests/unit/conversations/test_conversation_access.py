"""대화 이력 문서 접근권한 필터 테스트."""

import pytest

from app.conversations.access import (
    REVOKED_MESSAGE,
    filter_history_messages,
    mask_inaccessible_messages,
    referenced_document_ids,
)


def make_history(document_ids):
    return [
        {
            "role": "user",
            "content": "펌프 점검 방법을 알려줘",
            "sources": [],
        },
        {
            "role": "assistant",
            "content": "펌프 점검 절차입니다.",
            "sources": [
                {"document_id": document_id,
                 "filename": "manual.pdf",
                 "page_number": 1}
                for document_id in document_ids
            ],
        },
    ]


def test_complex_accessible_history_is_preserved():
    """접근 가능한 문서는 기존 이력에 유지한다."""
    messages = make_history([100])

    result = filter_history_messages(
        messages,
        allowed_ids={100},
    )

    assert result == messages
    assert len(result) == 2


def test_restricted_document_is_removed_from_history():
    """권한 없는 문서 답변은 Agent 이력에서 제거한다."""
    messages = make_history([100])

    result = filter_history_messages(
        messages,
        allowed_ids=set(),
    )

    assert result == []


def test_mixed_sources_are_all_rejected():
    """두 출처 중 하나라도 권한이 없으면 답변 전체를 제외한다."""
    messages = make_history([100, 200])

    result = filter_history_messages(
        messages,
        allowed_ids={100},
    )

    assert result == []


def test_revoked_answer_is_masked():
    """기존 대화 조회에서는 답변과 출처를 숨긴다."""
    messages = make_history([100])

    result = mask_inaccessible_messages(
        messages,
        allowed_ids=set(),
    )

    assert len(result) == 2
    assert result[1]["content"] == REVOKED_MESSAGE
    assert result[1]["sources"] == []

    # 원본 DB 조회 객체는 변경하지 않는다.
    assert messages[1]["content"] == "펌프 점검 절차입니다."


def test_accessible_answer_is_not_masked():
    messages = make_history([100])

    result = mask_inaccessible_messages(
        messages,
        allowed_ids={100},
    )

    assert result[1]["content"] == "펌프 점검 절차입니다."


def test_document_ids_are_collected():
    messages = make_history([100, 200])

    assert referenced_document_ids(messages) == {
        100, 200
    }


@pytest.mark.parametrize(
    "invalid_id",
    [None, "100", True, -1],
)
def test_invalid_document_source_is_rejected(invalid_id):
    messages = make_history([invalid_id])

    assert filter_history_messages(
        messages,
        allowed_ids={100},
    ) == []


def test_invalid_source_does_not_crash():
    """잘못된 출처가 있어도 예외 없이 안전하게 처리한다."""
    messages = make_history([100])
    messages[1]["sources"].append(None)

    document_ids = referenced_document_ids(messages)

    assert document_ids == {100}

    # 정상 출처가 있어도 잘못된 출처가 섞이면 답변을 거부한다.
    assert filter_history_messages(
        messages,
        allowed_ids={100},
    ) == []


def test_invalid_source_is_masked():
    """비정상 출처가 포함된 답변은 조회 시 마스킹한다."""
    messages = make_history([100])
    messages[1]["sources"].append("invalid")

    result = mask_inaccessible_messages(
        messages,
        allowed_ids={100},
    )

    assert result[1]["content"] == REVOKED_MESSAGE
    assert result[1]["sources"] == []


# 비정상 데이터는 차단하면서 일반적인 AI 채팅은 유지되는지 확인
@pytest.mark.parametrize(
    "invalid_sources",
    [
        None,
        {},
        123,
        "invalid",
        [None],
        [{"document_id": 100}],
        [{
            "document_id": 100,
            "filename": "manual.pdf",
            "page_number": 0,
        }],
    ],
)
def test_invalid_sources_are_rejected(invalid_sources):
    messages = make_history([100])
    messages[1]["sources"] = invalid_sources

    assert referenced_document_ids(messages) in (
        set(),
        {100},
    )

    assert filter_history_messages(
        messages,
        allowed_ids={100},
    ) == []

    masked = mask_inaccessible_messages(
        messages,
        allowed_ids={100},
    )

    assert masked[1]["content"] == REVOKED_MESSAGE
    assert masked[1]["sources"] == []


def test_empty_sources_preserve_general_chat():
    messages = make_history([])
    messages[1]["content"] = "일반적인 AI 답변입니다."

    assert filter_history_messages(
        messages,
        allowed_ids=set(),
    ) == messages


def test_mask_diagnostics_preserve_unrelated_answer_and_hide_content(caplog):
    import logging

    old = make_history([100])
    old[1]["sequence_number"] = 2
    old[1]["content"] = "비공개 본문"
    new = make_history([])
    new[1]["sequence_number"] = 4
    new[1]["content"] = "정상 기능 안내"

    with caplog.at_level(logging.INFO, logger="app.conversations.access"):
        result = mask_inaccessible_messages(old + new, allowed_ids=set())

    assert result[1]["content"] == REVOKED_MESSAGE
    assert result[3]["content"] == "정상 기능 안내"
    assert "sequence=2 sources=1 missing_documents=1" in caplog.text
    assert "sequence=4" not in caplog.text
    assert "비공개 본문" not in caplog.text
