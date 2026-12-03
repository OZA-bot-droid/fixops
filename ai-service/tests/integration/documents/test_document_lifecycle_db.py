import os
from contextlib import contextmanager
from uuid import uuid4

import psycopg
import pytest

from app.documents import service
from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import PgVectorStore
from app.rag.retriever import RagRetriever
from tests.helpers.mock_embedding import MockEmbedding


def unique_id() -> int:
    """테스트 데이터의 ID 충돌을 방지한다."""
    return uuid4().int % (2**62 - 1) + 1


@pytest.fixture
def connection():
    """실제 PostgreSQL에 연결하고 테스트 종료 시 롤백한다."""

    url = os.getenv("RAG_TEST_DATABASE_URL")

    if not url:
        pytest.fail("RAG_TEST_DATABASE_URL is required")

    conn = psycopg.connect(url, autocommit=False)

    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


def prepare_document(
    connection,
    *,
    complex_id: int | None,
):
    """테스트용 문서, Chunk, Grant를 DB에 저장한다."""

    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()

    store = PgVectorStore(connection)

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="pump_manual.pdf",
    )

    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="pump_manual.pdf",
            page_number=1,
            chunk_index=0,
            content="Pump maintenance",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding({
            "pump": [1.0, 0.0, 0.0],
        }),
    )

    return {
        "store": store,
        "retriever": retriever,
        "document_id": document_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "member_id": member_id,
    }


def search_document(data, *, member_id=None):
    """인증 범위를 적용한 실제 RAG SQL 검색."""

    return data["retriever"].retrieve_for_member(
        query="pump",
        member_id=member_id or data["member_id"],
        organization_id=data["organization_id"],
        complex_id=data["complex_id"],
        role="TECHNICIAN",
    )


@pytest.mark.parametrize("factory", [True, False])
def test_deactivation_removes_document_from_search(
    connection,
    monkeypatch,
    factory,
):
    """FACTORY와 BUILDING의 비활성화 및 검색 제외 검증."""

    complex_id = None if factory else unique_id()

    data = prepare_document(
        connection,
        complex_id=complex_id,
    )

    assert len(search_document(data)) == 1

    @contextmanager
    def fake_connect():
        yield connection

    monkeypatch.setattr(
        service,
        "connect_database",
        fake_connect,
    )

    deleted = service.deactivate_pdf_document(
        document_id=data["document_id"],
        organization_id=data["organization_id"],
        complex_id=complex_id,
        member_id=data["member_id"],
    )

    assert deleted is True

    row = connection.execute(
        """
        SELECT is_active
        FROM rag_documents
        WHERE id = %s
        """,
        (data["document_id"],),
    ).fetchone()

    assert row == (False,)

    remaining = connection.execute(
        """
        SELECT count(*)
        FROM rag_chunks
        WHERE document_id = %s
        """,
        (data["document_id"],),
    ).fetchone()[0]

    assert remaining == 0
    assert search_document(data) == []


def test_grant_revocation_removes_only_target_access(
    connection,
):
    """Grant 회수 후 대상 회원만 검색할 수 없어야 한다."""

    data = prepare_document(
        connection,
        complex_id=unique_id(),
    )

    second_member_id = unique_id()

    data["store"].grant_document_access(
        document_id=data["document_id"],
        member_id=second_member_id,
    )

    assert len(search_document(data)) == 1
    assert len(
        search_document(data, member_id=second_member_id)
    ) == 1

    # 이미 구현된 Store의 Grant 회수 메서드를 사용
    revoked = data["store"].revoke_document_access(
        document_id=data["document_id"],
        member_id=second_member_id,
    )

    assert revoked == 1

    # 회수된 회원은 검색 불가
    assert search_document(
        data, member_id=second_member_id
    ) == []

    # 기존 회원은 계속 검색 가능
    assert len(search_document(data)) == 1


def test_reindex_updates_embeddings_in_postgresql(
    connection,
    monkeypatch,
):
    """저장된 Chunk를 재색인하고 실제 벡터 갱신을 검증한다."""

    data = prepare_document(
        connection,
        complex_id=None,
    )

    document_id = data["document_id"]

    original = connection.execute(
        """
        SELECT id, content, embedding::text
        FROM rag_chunks
        WHERE document_id = %s
        """,
        (document_id,),
    ).fetchone()

    @contextmanager
    def fake_connect():
        yield connection

    monkeypatch.setattr(
        service,
        "connect_database",
        fake_connect,
    )

    new_embedding = MockEmbedding({
        "Pump maintenance": [0.0, 1.0, 0.0],
    })

    monkeypatch.setattr(
        service,
        "get_embedding_model",
        lambda: new_embedding,
    )

    result = service.reindex_pdf_document(
        document_id=document_id,
        organization_id=data["organization_id"],
        complex_id=None,
        member_id=data["member_id"],
    )

    assert result["document_id"] == document_id
    assert result["chunk_count"] == 1
    assert result["embedding_dimension"] == 3

    updated = connection.execute(
        """
        SELECT id, content, embedding::text
        FROM rag_chunks
        WHERE document_id = %s
        """,
        (document_id,),
    ).fetchone()

    # Chunk ID 및 원문은 변경되지 않는다
    assert updated[0] == original[0]
    assert updated[1] == original[1]

    # Embedding만 새 벡터로 변경된다
    assert updated[2] == "[0,1,0]"
    assert updated[2] != original[2]

    # 재색인 후에도 기존 Grant로 검색 가능
    assert len(search_document(data)) == 1


def test_other_organization_cannot_reindex(
    connection,
    monkeypatch,
):
    """다른 조직의 문서를 재색인할 수 없다."""

    data = prepare_document(
        connection,
        complex_id=None,
    )

    @contextmanager
    def fake_connect():
        yield connection

    monkeypatch.setattr(
        service,
        "connect_database",
        fake_connect,
    )

    # 권한 없는 요청에서는 Embedding 호출이 발생하면 안 됨
    def forbidden_embedding():
        raise AssertionError(
            "Embedding must not run for unauthorized scope"
        )

    monkeypatch.setattr(
        service,
        "get_embedding_model",
        forbidden_embedding,
    )

    result = service.reindex_pdf_document(
        document_id=data["document_id"],
        organization_id=unique_id(),
        complex_id=None,
        member_id=data["member_id"],
    )

    assert result is None
    assert len(search_document(data)) == 1
