import os
from uuid import uuid4

import psycopg
import pymupdf
import pytest
from dotenv import load_dotenv

from app.rag.ingestion_pipeline import RagIngestionPipeline
from app.rag.openai_embedding import get_embedding_model
from app.rag.pgvector_store import PgVectorStore

load_dotenv()


def unique_id() -> int:
    return uuid4().int % (2**62 - 1) + 1


@pytest.fixture
def embedding_model():
    # 실제 API 테스트는 명시적으로 활성화
    if os.getenv("RUN_REAL_EMBEDDING_TESTS") != "1":
        pytest.skip("Real embedding tests are disabled")

    return get_embedding_model()


@pytest.fixture
def db_connection(embedding_model):
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail(
            "RAG_TEST_DATABASE_URL must be configured"
        )

    connection = psycopg.connect(
        database_url,
        autocommit=False,
    )

    try:
        yield connection
    finally:
        connection.rollback()
        connection.close()


def test_real_openai_embedding(embedding_model):
    vector = embedding_model.embed_query(
        "급수 펌프의 압력 저하 원인은 무엇인가요?"
    )

    assert len(vector) == 1536
    assert any(value != 0 for value in vector)


def test_real_rag_ingestion_and_search(
    embedding_model,
    db_connection,
):
    with pymupdf.open() as pdf:
        page = pdf.new_page()
        page.insert_text(
            (72, 72),
            "Pump maintenance requires regular bearing inspection.",
        )
        pdf_bytes = pdf.tobytes()

    store = PgVectorStore(db_connection)
    pipeline = RagIngestionPipeline(
        store=store,
        embedding_model=embedding_model,
    )

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    result = pipeline.ingest(
        pdf_bytes=pdf_bytes,
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="pump_manual.pdf",
    )

    assert result.chunk_count == 1
    assert result.embedding_dimension == 1536

    query_vector = embedding_model.embed_query(
        "How should pump bearings be maintained?"
    )

    matches = store.search(
        query_embedding=query_vector,
        organization_id=organization_id,
        complex_id=complex_id,
        top_k=3,
    )

    assert len(matches) == 1
    assert matches[0].chunk.document_id == document_id
    assert matches[0].chunk.page_number == 1
    assert "bearing inspection" in matches[0].chunk.content
