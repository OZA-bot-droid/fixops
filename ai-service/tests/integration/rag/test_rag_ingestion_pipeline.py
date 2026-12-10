import os
from uuid import uuid4

import psycopg
import pymupdf
import pytest
from dotenv import load_dotenv

from app.rag.document_models import DocumentChunk
from app.rag.ingestion_pipeline import RagIngestionPipeline
from app.rag.pgvector_store import PgVectorStore
from tests.helpers.mock_embedding import MockEmbedding

load_dotenv()


def unique_id() -> int:
    return uuid4().int % (2**62 - 1) + 1


def make_pdf(*texts: str) -> bytes:
    with pymupdf.open() as document:
        for text in texts:
            page = document.new_page()
            page.insert_text(
                (72, 72),
                text,
            )

        return document.tobytes()


@pytest.fixture
def connection():
    database_url = os.getenv("RAG_TEST_DATABASE_URL")

    if not database_url:
        pytest.fail(
            "RAG_TEST_DATABASE_URL must be configured"
        )

    with psycopg.connect(
        database_url,
        autocommit=False,
    ) as conn:
        result = conn.execute(
            "SELECT to_regclass('public.rag_chunks')"
        ).fetchone()

        if result is None or result[0] is None:
            pytest.fail(
                "rag_chunks table does not exist"
            )

        try:
            yield conn
        finally:
            conn.rollback()


def test_ingest_pdf_and_search(connection):
    store = PgVectorStore(connection)

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    model = MockEmbedding(
        {
            "Pump maintenance": [1.0, 0.0, 0.0],
            "Motor inspection": [0.0, 1.0, 0.0],
            "pump question": [1.0, 0.0, 0.0],
        }
    )

    pipeline = RagIngestionPipeline(
        store=store,
        embedding_model=model,
    )

    result = pipeline.ingest(
        pdf_bytes=make_pdf(
            "Pump maintenance",
            "Motor inspection",
        ),
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
    )

    assert result.document_id == document_id
    assert result.page_count == 2
    assert result.chunk_count == 2
    assert result.embedding_dimension == 3

    matches = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=model.embed_query(
            "pump question"
        ),
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert len(matches) == 2
    assert matches[0].chunk.content == (
        "Pump maintenance"
    )
    assert matches[0].chunk.filename == "manual.pdf"
    assert matches[0].chunk.page_number == 1


def test_reindex_replaces_existing_chunks(connection):
    store = PgVectorStore(connection)

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    model = MockEmbedding(
        {
            "Old manual": [1.0, 0.0, 0.0],
            "New manual": [0.0, 1.0, 0.0],
        }
    )

    pipeline = RagIngestionPipeline(
        store=store,
        embedding_model=model,
    )

    common = {
        "document_id": document_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "filename": "manual.pdf",
    }

    pipeline.ingest(
        pdf_bytes=make_pdf("Old manual"),
        **common,
    )

    pipeline.ingest(
        pdf_bytes=make_pdf("New manual"),
        **common,
    )

    matches = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[0.0, 1.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert len(matches) == 1
    assert matches[0].chunk.content == "New manual"


def test_embedding_failure_preserves_existing_data(
    connection,
):
    store = PgVectorStore(connection)

    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    good_pipeline = RagIngestionPipeline(
        store=store,
        embedding_model=MockEmbedding(
            {"Existing manual": [1.0, 0.0, 0.0]}
        ),
    )

    params = {
        "document_id": document_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "filename": "manual.pdf",
    }

    good_pipeline.ingest(
        pdf_bytes=make_pdf("Existing manual"),
        **params,
    )

    failing_pipeline = RagIngestionPipeline(
        store=store,
        embedding_model=MockEmbedding(
            {"Different text": [0.0, 1.0, 0.0]}
        ),
    )

    with pytest.raises(ValueError):
        failing_pipeline.ingest(
            pdf_bytes=make_pdf("Missing embedding"),
            **params,
        )

    matches = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert len(matches) == 1
    assert matches[0].chunk.content == (
        "Existing manual"
    )


def test_database_failure_rolls_back_reindex(connection):
    organization_id = unique_id()
    complex_id = unique_id()
    document_id = unique_id()

    store = PgVectorStore(connection)

    params = {
        "document_id": document_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "filename": "manual.pdf",
    }

    original = RagIngestionPipeline(
        store=store,
        embedding_model=MockEmbedding(
            {"Original": [1.0, 0.0, 0.0]}
        ),
    )

    original.ingest(
        pdf_bytes=make_pdf("Original"),
        **params,
    )

    class FailingStore(PgVectorStore):
        def __init__(self, conn):
            super().__init__(conn)
            self.insert_count = 0

        def insert(
            self,
            *,
            chunk: DocumentChunk,
            embedding: list[float],
        ) -> None:
            self.insert_count += 1

            if self.insert_count == 2:
                raise RuntimeError(
                    "Simulated database failure"
                )

            super().insert(
                chunk=chunk,
                embedding=embedding,
            )

    failing_pipeline = RagIngestionPipeline(
        store=FailingStore(connection),
        embedding_model=MockEmbedding(
            {
                "New page 1": [0.0, 1.0, 0.0],
                "New page 2": [0.0, 0.0, 1.0],
            }
        ),
    )

    with pytest.raises(
        RuntimeError,
        match="Simulated database failure",
    ):
        failing_pipeline.ingest(
            pdf_bytes=make_pdf(
                "New page 1",
                "New page 2",
            ),
            **params,
        )

    matches = store.search_for_member(
        embedding_model="text-embedding-3-small",
        member_id=1,
        role="ADMIN",
        query_embedding=[1.0, 0.0, 0.0],
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert len(matches) == 1
    assert matches[0].chunk.content == "Original"