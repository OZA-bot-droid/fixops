"""Regression checks for the conversation history sequence boundary."""
from contextlib import nullcontext
from unittest.mock import MagicMock, Mock
from uuid import uuid4

from app.conversations import service
from app.db.repositories import conversation_repository as repo


def test_context_uses_conversation_sequence_boundary(monkeypatch):
    connection = MagicMock()
    conversation_id = uuid4()
    monkeypatch.setattr(service, "connect_database", lambda: nullcontext(connection))
    monkeypatch.setattr(repo, "get_conversation", Mock(return_value={
        "complex_id": 3, "next_message_seq": 21,
    }))
    recent = Mock(return_value=[])
    monkeypatch.setattr(repo, "get_recent_chat_messages", recent)
    monkeypatch.setattr(service, "get_allowed_document_ids", Mock(return_value=set()))
    service._load_conversation_context(
        conversation_id=conversation_id, member_id=1,
        organization_id=2, role="ADMIN",
    )
    recent.assert_called_once_with(
        connection, conversation_id=conversation_id,
        before_sequence=21, limit=20,
    )


def test_recent_history_sql_binds_sequence_boundary():
    connection = MagicMock()
    cursor = connection.cursor.return_value.__enter__.return_value
    cursor.fetchall.return_value = []
    conversation_id = uuid4()
    repo.get_recent_chat_messages(connection, conversation_id=conversation_id,
                                  before_sequence=21)
    sql, params = cursor.execute.call_args.args
    assert "sequence_number < %s" in sql
    assert params == (conversation_id, 21, 21, 20)
