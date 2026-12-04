import pytest
from fastapi import HTTPException

from app.conversations.streaming import classify_stream_error


@pytest.mark.parametrize(
    "detail,code,retryable",
    [
        ("Request already processing", "REQUEST_IN_PROGRESS", True),
        ("IDEMPOTENCY_KEY_REUSE", "IDEMPOTENCY_KEY_REUSE", False),
        ("Conversation start conflict", "CHAT_CONFLICT", False),
    ],
)
def test_conflict_classification(detail, code, retryable):
    assert classify_stream_error(HTTPException(409, detail)) == {
        "code": code,
        "retryable": retryable,
    }
