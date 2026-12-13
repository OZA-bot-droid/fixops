"""Conversation responses must retain typed PDF source metadata."""

from datetime import UTC, datetime
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.schemas.conversation import (
    ConversationCreate,
    ConversationStartRequest,
    MessageCreate,
    MessageResponse,
)
from app.schemas.rag_source import RagSource


def test_conversation_message_retains_rag_source():
    message = MessageResponse(
        id=uuid4(),
        conversation_id=uuid4(),
        sequence_number=1,
        role="assistant",
        content="점검 답변",
        sources=[RagSource(document_id=10, filename="manual.pdf", page_number=2)],
        created_at=datetime.now(UTC),
    )

    assert message.model_dump()["sources"] == [
        {"document_id": 10, "filename": "manual.pdf", "page_number": 2}
    ]


def test_conversation_source_rejects_invalid_document_id():
    with pytest.raises(ValidationError):
        RagSource(document_id=0, filename="manual.pdf", page_number=2)


@pytest.mark.parametrize(
    "value",
    ["", "   ", "\n\t"],
)
@pytest.mark.parametrize(
    "schema, field",
    [
        (ConversationCreate, "title"),
        (MessageCreate, "message"),
        (ConversationStartRequest, "message"),
    ],
)
def test_conversation_rejects_blank_input(
    schema,
    field,
    value,
):
    """대화 생성 및 메시지 요청에서 빈 문자열과 공백을 거부한다."""
    with pytest.raises(ValidationError):
        schema(**{field: value})


@pytest.mark.parametrize(
    "schema, field",
    [
        (ConversationCreate, "title"),
        (MessageCreate, "message"),
        (ConversationStartRequest, "message"),
    ],
)
def test_conversation_preserves_valid_input(
    schema,
    field,
):
    """유효한 입력 문자열의 원본 내용을 유지한다."""
    value = "  펌프 점검 방법  "
    result = schema(**{field: value})

    assert getattr(result, field) == value
