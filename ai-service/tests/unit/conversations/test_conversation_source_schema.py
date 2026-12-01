"""Conversation responses must retain typed PDF source metadata."""

from datetime import UTC, datetime
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.schemas.conversation import MessageResponse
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
