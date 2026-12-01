import os
from uuid import uuid4

import psycopg
import pytest
from dotenv import load_dotenv

from app.db.repositories import document_repository as repo
from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import PgVectorStore

load_dotenv()


def unique_id():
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


def test_same_scope_admin_can_manage_document(connection):
    store = PgVectorStore(connection)

    document_id = unique_id()
    organization_id = unique_id()
    complex_id = unique_id()

    admin_a = unique_id()
    admin_b = unique_id()

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
    )

    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="manual.pdf",
            page_number=1,
            chunk_index=0,
            content="Pump inspection manual",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    # ADMIN A에게만 개별 Grant 부여
    store.grant_document_access(
        document_id=document_id,
        member_id=admin_a,
    )

    # 같은 범위의 ADMIN B도 문서 관리 가능
    documents = repo.list_accessible_documents(
        connection,
        organization_id=organization_id,
        complex_id=complex_id,
        member_id=admin_b,
    )

    assert any(
        item["document_id"] == document_id
        for item in documents
    )

    assert repo.lock_manageable_document(
        connection,
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        member_id=admin_b,
    )

    chunks = repo.list_reindexable_chunks(
        connection,
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        member_id=admin_b,
    )

    assert len(chunks) == 1

    # 다른 조직에서는 관리 불가
    assert not repo.lock_manageable_document(
        connection,
        document_id=document_id,
        organization_id=unique_id(),
        complex_id=complex_id,
        member_id=admin_b,
    )

    # 다른 단지에서도 관리 불가
    assert not repo.lock_manageable_document(
        connection,
        document_id=document_id,
        organization_id=organization_id,
        complex_id=unique_id(),
        member_id=admin_b,
    )
