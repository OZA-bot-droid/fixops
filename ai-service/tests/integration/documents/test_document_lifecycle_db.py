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


@pytest.fixture(params=["vector", "keyword"])
def search_method(request):
    """문서 생명주기를 두 검색 방식에서 검증."""
    return request.param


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
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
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


def search_document(
    data,
    *,
    search_method,
    member_id=None,
):
    """인증 범위를 적용한 실제 RAG SQL 검색."""

    params = {
        "query": "pump",
        "member_id": member_id or data["member_id"],
        "organization_id": data["organization_id"],
        "complex_id": data["complex_id"],
        "role": "TECHNICIAN",
    }

    if search_method == "keyword":
        return data["store"].search_keywords_for_member(
            embedding_model="text-embedding-3-small",
            embedding_dimension=3,
            **params,
        )

    return data["retriever"].retrieve_for_member(
        **params,
    )


@pytest.mark.parametrize("factory", [True, False])
def test_deactivation_removes_document_from_search(
    connection,
    monkeypatch,
    factory,
    search_method,
):
    """FACTORY와 BUILDING의 비활성화 및 검색 제외 검증."""

    complex_id = None if factory else unique_id()

    data = prepare_document(
        connection,
        complex_id=complex_id,
    )

    assert len(
        search_document(
            data,
            search_method=search_method,
        )
    ) == 1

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
    assert search_document(
        data,
        search_method=search_method,
    ) == []


def test_grant_revocation_removes_only_target_access(
    connection,
    search_method,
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

    assert len(
        search_document(
            data,
            search_method=search_method,
        )
    ) == 1
    assert len(
        search_document(
            data,
            search_method=search_method,
            member_id=second_member_id,
        )
    ) == 1

    # 이미 구현된 Store의 Grant 회수 메서드를 사용
    revoked = data["store"].revoke_document_access(
        document_id=data["document_id"],
        member_id=second_member_id,
    )

    assert revoked == 1

    # 회수된 회원은 검색 불가
    assert search_document(
        data,
        search_method=search_method,
        member_id=second_member_id,
    ) == []

    # 기존 회원은 계속 검색 가능
    assert len(
        search_document(
            data,
            search_method=search_method,
        )
    ) == 1
