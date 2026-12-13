from unittest.mock import MagicMock

import pytest

from app.conversations.access import (
    REVOKED_MESSAGE,
    get_allowed_document_ids,
    mask_inaccessible_messages,
    message_is_accessible,
    referenced_document_ids,
)
from app.conversations.history import build_conversation_history


@pytest.mark.parametrize("role,active,expected", [
    ("ADMIN", True, True), ("ADMIN", False, False),
    ("TECHNICIAN", True, False), ("USER", True, False),
])
def test_listing_dependencies(role, active, expected):
    message = {"role": "assistant", "content": "manual.pdf", "sources": [
        {"kind": "document_listing", "document_ids": [7]},
    ]}
    connection = MagicMock()
    connection.execute.return_value.fetchall.return_value = [(7,)] if active else []
    allowed = get_allowed_document_ids(
        connection, document_ids=referenced_document_ids([message]),
        member_id=1, organization_id=2, complex_id=3, role=role,
    )
    assert message_is_accessible(message, allowed) is expected
    masked = mask_inaccessible_messages([message], allowed)[0]
    assert masked["sources"] == []
    assert masked["content"] == ("manual.pdf" if expected else REVOKED_MESSAGE)
    assert build_conversation_history([message])[0].content == "manual.pdf"


def test_empty_listing_still_requires_admin():
    message = {"role": "assistant", "content": "No documents", "sources": [
        {"kind": "document_listing", "document_ids": []},
    ]}
    connection = MagicMock()
    for role in ("ADMIN", "TECHNICIAN"):
        allowed = get_allowed_document_ids(
            connection, document_ids=referenced_document_ids([message]),
            member_id=1, organization_id=2, complex_id=3, role=role,
        )
        assert message_is_accessible(message, allowed) is (role == "ADMIN")
    connection.execute.assert_not_called()
