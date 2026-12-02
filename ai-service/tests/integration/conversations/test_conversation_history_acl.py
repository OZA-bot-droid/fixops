"""과거 대화 출처의 실제 DB 접근권한 검증."""

import os
from uuid import uuid4

import psycopg
import pytest

from app.conversations.access import (
    get_allowed_document_ids,
)
from app.rag.pgvector_store import PgVectorStore


def unique_id() -> int:
    return uuid4().int % (2**62 - 1) + 1


@pytest.fixture
def connection():
    url = os.getenv("RAG_TEST_DATABASE_URL")
    if not url:
        pytest.fail("RAG_TEST_DATABASE_URL is required")

    conn = psycopg.connect(url, autocommit=False)
    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


@pytest.mark.parametrize("complex_id", [None, 100])
def test_visibility_changes_affect_history_access(
    connection,
    complex_id,
):
    """COMPLEX → RESTRICTED 전환 후 접근이 차단된다."""
    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()

    store = PgVectorStore(connection)
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
        visibility="COMPLEX",
    )

    params = {
        "connection": connection,
        "document_ids": {document_id},
        "member_id": member_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "role": "TECHNICIAN",
    }

    # 1. COMPLEX: 개별 Grant 없이 접근 가능
    assert get_allowed_document_ids(**params) == {
        document_id
    }

    # 2. RESTRICTED: Grant가 없다면 접근 불가
    connection.execute(
        """
        UPDATE rag_documents
        SET visibility = 'RESTRICTED'
        WHERE id = %s
        """,
        (document_id,),
    )

    assert get_allowed_document_ids(**params) == set()

    # 3. Grant 부여 후 다시 접근 가능
    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    assert get_allowed_document_ids(**params) == {
        document_id
    }

    # 4. Grant 회수 후 접근 불가
    store.revoke_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    assert get_allowed_document_ids(**params) == set()

    # 5. COMPLEX로 복구하면 다시 접근 가능
    connection.execute(
        """
        UPDATE rag_documents
        SET visibility = 'COMPLEX'
        WHERE id = %s
        """,
        (document_id,),
    )

    assert get_allowed_document_ids(**params) == {
        document_id
    }

    # 6. 비활성화된 문서는 접근 불가
    connection.execute(
        """
        UPDATE rag_documents
        SET is_active = FALSE
        WHERE id = %s
        """,
        (document_id,),
    )

    assert get_allowed_document_ids(**params) == set()


def test_other_scope_cannot_reuse_document_history(connection):
    """다른 조직·단지의 과거 출처를 재사용할 수 없다."""
    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()
    complex_id = unique_id()

    store = PgVectorStore(connection)
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
        visibility="COMPLEX",
    )

    base = {
        "connection": connection,
        "document_ids": {document_id},
        "member_id": member_id,
        "role": "TECHNICIAN",
    }

    assert get_allowed_document_ids(
        **base,
        organization_id=organization_id,
        complex_id=complex_id,
    ) == {document_id}

    assert get_allowed_document_ids(
        **base,
        organization_id=unique_id(),
        complex_id=complex_id,
    ) == set()

    assert get_allowed_document_ids(
        **base,
        organization_id=organization_id,
        complex_id=unique_id(),
    ) == set()


def test_admin_can_access_restricted_document_without_grant(connection):
    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()
    store = PgVectorStore(connection)
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        filename="admin_only.pdf",
        visibility="RESTRICTED",
    )
    params = dict(
        connection=connection,
        document_ids={document_id},
        member_id=member_id,
        organization_id=organization_id,
        complex_id=None,
    )
    assert get_allowed_document_ids(**params, role="ADMIN") == {document_id}
    assert get_allowed_document_ids(**params, role="TECHNICIAN") == set()
    assert get_allowed_document_ids(**params, role="USER") == set()


def test_user_cannot_access_complex_document_history(connection):
    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()
    store = PgVectorStore(connection)
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        filename="shared.pdf",
        visibility="COMPLEX",
    )
    params = dict(
        connection=connection,
        document_ids={document_id},
        member_id=member_id,
        organization_id=organization_id,
        complex_id=None,
    )
    assert get_allowed_document_ids(**params, role="USER") == set()
    assert get_allowed_document_ids(**params, role="TECHNICIAN") == {document_id}
