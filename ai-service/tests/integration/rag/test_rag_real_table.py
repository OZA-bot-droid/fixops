import os
from uuid import uuid4

import psycopg
import pytest
from dotenv import load_dotenv

from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import PgVectorStore

load_dotenv()


def unique_id() -> int:
    # PostgreSQL BIGINT 범위 안에서 테스트용 양수 생성
    return uuid4().int % (2**62 - 1) + 1


@pytest.fixture
def real_db_connection():
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail("RAG_TEST_DATABASE_URL must be configured")

    connection = psycopg.connect(
        database_url,
        autocommit=False,
    )

    try:
        # 실제 rag_chunks 테이블 존재 여부 확인
        result = connection.execute(
            "SELECT to_regclass('public.rag_chunks')"
        ).fetchone()

        if result is None or result[0] is None:
            pytest.fail("rag_chunks table does not exist")

        yield connection

    finally:
        # 정상·실패 여부와 관계없이 테스트 데이터를 롤백
        connection.rollback()
        connection.close()


def make_chunk(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int,
    page_number: int,
    content: str,
) -> DocumentChunk:
    return DocumentChunk(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="day7_test_manual.pdf",
        page_number=page_number,
        chunk_index=0,
        content=content,
    )


def test_real_table_insert_and_similarity(real_db_connection):
    store = PgVectorStore(real_db_connection)

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="day7_test_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )

    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            page_number=1,
            content="펌프 유지보수 방법",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            page_number=2,
            content="엘리베이터 안전 점검",
        ),
        embedding=[0.0, 1.0, 0.0],
    )

    results = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
        top_k=2,
    )

    assert len(results) == 2

    assert results[0].chunk.content == "펌프 유지보수 방법"
    assert results[0].score == pytest.approx(1.0)
    assert results[0].chunk.document_id == document_id
    assert results[0].chunk.page_number == 1
    assert results[0].chunk.filename == "day7_test_manual.pdf"

    assert results[1].chunk.content == "엘리베이터 안전 점검"


def test_real_table_scope_filter(real_db_connection):
    store = PgVectorStore(real_db_connection)

    organization_id = unique_id()
    other_organization_id = unique_id()
    complex_id = unique_id()
    other_complex_id = unique_id()

    # 검색 대상 조직·단지
    document_id = unique_id()
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="day7_test_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )
    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            page_number=1,
            content="허용된 문서",
        ),
        embedding=[0.8, 0.2, 0.0],
    )

    # 다른 조직 문서
    document_id = unique_id()
    store.register_document(
        document_id=document_id,
        organization_id=other_organization_id,
        complex_id=complex_id,
        filename="day7_test_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=other_organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )
    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=other_organization_id,
            complex_id=complex_id,
            page_number=1,
            content="다른 조직의 문서",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    # 같은 조직이지만 다른 단지 문서
    document_id = unique_id()
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=other_complex_id,
        filename="day7_test_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=other_complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )
    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=other_complex_id,
            page_number=1,
            content="다른 단지의 문서",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    results = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
        top_k=10,
    )

    assert len(results) == 1
    assert results[0].chunk.content == "허용된 문서"
    assert results[0].chunk.organization_id == organization_id
    assert results[0].chunk.complex_id == complex_id


def test_real_table_transaction_rollback(real_db_connection):
    store = PgVectorStore(real_db_connection)

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="day7_test_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )

    store.insert(
        chunk=make_chunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            page_number=1,
            content="롤백 테스트 문서",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    # 같은 트랜잭션에서는 삽입된 데이터를 확인할 수 있음
    results_before = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert len(results_before) == 1

    # 실제 트랜잭션 롤백
    real_db_connection.rollback()

    results_after = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert results_after == []