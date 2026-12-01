import os

import psycopg
import pytest

from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import (
    PgVectorStore,
    serialize_vector,
)


@pytest.fixture
def db_connection():
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail("RAG_TEST_DATABASE_URL must be configured for DB tests")

    with psycopg.connect(database_url) as connection:
        # 이번 연결에서만 존재하는 임시 테이블
        connection.execute(
            """
            CREATE TEMP TABLE rag_chunks (
                document_id BIGINT NOT NULL,
                organization_id BIGINT NOT NULL,
                complex_id BIGINT NOT NULL,
                filename TEXT NOT NULL,
                page_number INTEGER NOT NULL,
                chunk_index INTEGER NOT NULL,
                content TEXT NOT NULL,
                embedding vector(3) NOT NULL
            ) ON COMMIT DROP
            """
        )

        yield connection


def make_chunk(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int,
    content: str,
) -> DocumentChunk:
    return DocumentChunk(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
        page_number=1,
        chunk_index=0,
        content=content,
    )


def test_pgvector_insert_and_search(db_connection):
    store = PgVectorStore(db_connection)

    store.insert(
        chunk=make_chunk(
            document_id=1,
            organization_id=10,
            complex_id=20,
            content="펌프 점검 방법",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    store.insert(
        chunk=make_chunk(
            document_id=2,
            organization_id=10,
            complex_id=20,
            content="엘리베이터 점검 방법",
        ),
        embedding=[0.0, 1.0, 0.0],
    )

    results = store.search(
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=10,
        complex_id=20,
        top_k=2,
    )

    assert len(results) == 2
    assert results[0].chunk.content == "펌프 점검 방법"
    assert results[0].score == pytest.approx(1.0)


def test_pgvector_scope_filter(db_connection):
    store = PgVectorStore(db_connection)

    store.insert(
        chunk=make_chunk(
            document_id=1,
            organization_id=10,
            complex_id=20,
            content="조직 10 문서",
        ),
        embedding=[0.8, 0.2, 0.0],
    )

    store.insert(
        chunk=make_chunk(
            document_id=2,
            organization_id=99,
            complex_id=20,
            content="다른 조직 문서",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    results = store.search(
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=10,
        complex_id=20,
    )

    assert len(results) == 1
    assert results[0].chunk.document_id == 1
    assert results[0].chunk.organization_id == 10


def test_pgvector_empty_result(db_connection):
    store = PgVectorStore(db_connection)

    results = store.search(
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=10,
        complex_id=20,
    )

    assert results == []


@pytest.mark.parametrize(
    "embedding",
    [
        [],
        [0.0, 0.0, 0.0],
        [float("nan"), 0.0, 1.0],
        [float("inf"), 0.0, 1.0],
    ],
)
def test_invalid_embedding(embedding):
    with pytest.raises(ValueError):
        serialize_vector(embedding)