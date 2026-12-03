from copy import deepcopy
from unittest.mock import Mock

from app.conversations.access import (
    REVOKED_MESSAGE,
    mask_cached_response,
)


def make_cached_response():
    return {
        "user_message": {
            "role": "user",
            "content": "펌프 점검 방법",
            "sources": [],
        },
        "assistant_message": {
            "role": "assistant",
            "content": "제한 문서의 점검 절차",
            "sources": [
                {
                    "document_id": 100,
                    "filename": "manual.pdf",
                    "page_number": 1,
                }
            ],
        },
    }


def sanitize(response, connection, role):
    return mask_cached_response(
        response,
        connection,
        member_id=10,
        organization_id=20,
        complex_id=None,
        role=role,
    )


def test_revoked_document_is_masked_in_cache():
    connection = Mock()
    connection.execute.return_value.fetchall.return_value = []

    original = make_cached_response()
    snapshot = deepcopy(original)

    result = sanitize(original, connection, "TECHNICIAN")

    assert result["assistant_message"]["content"] == REVOKED_MESSAGE
    assert result["assistant_message"]["sources"] == []

    # 기존 캐시 객체를 변경하면 안 된다.
    assert original == snapshot

    # 사용자 질문은 유지한다.
    assert result["user_message"] == original["user_message"]


def test_accessible_document_is_preserved_in_cache():
    connection = Mock()
    connection.execute.return_value.fetchall.return_value = [(100,)]

    original = make_cached_response()

    result = sanitize(original, connection, "ADMIN")

    assert result == original

    # 현재 역할이 SQL에 전달되는지 검증한다.
    params = connection.execute.call_args.args[1]
    assert params[3] == "ADMIN"


def test_user_cannot_reuse_document_cache():
    connection = Mock()

    original = make_cached_response()
    result = sanitize(original, connection, "USER")

    assert result["assistant_message"]["content"] == REVOKED_MESSAGE
    assert result["assistant_message"]["sources"] == []

    # USER는 문서 ACL SQL 자체를 실행할 필요가 없다.
    connection.execute.assert_not_called()
