import os
from uuid import uuid4

import psycopg
import pytest
from dotenv import load_dotenv

from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import PgVectorStore
from app.rag.retriever import RagRetriever
from tests.helpers.mock_embedding import MockEmbedding

load_dotenv()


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


def test_retriever_filters_documents_in_database(connection):
    organization_id = unique_id()
    complex_id = unique_id()

    allowed_id = unique_id()
    denied_id = unique_id()

    store = PgVectorStore(connection)

    for document_id, content in [
        (allowed_id, "허용된 펌프 문서"),
        (denied_id, "비공개 펌프 문서"),
    ]:
        store.register_document(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="manual.pdf",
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
                filename="manual.pdf",
                page_number=1,
                chunk_index=0,
                content=content,
            ),
            embedding=[1.0, 0.0, 0.0],
        )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding(
            {
                "펌프 점검": [1.0, 0.0, 0.0],
            }
        ),
    )

    member_id = unique_id()
    store.grant_document_access(document_id=allowed_id, member_id=member_id)

    results = retriever.retrieve_for_member(
        query="펌프 점검",
        organization_id=organization_id,
        complex_id=complex_id,
        member_id=member_id,
        role="TECHNICIAN",
        top_k=10,
    )

    assert len(results) == 1
    assert results[0].chunk.document_id == allowed_id
    assert results[0].chunk.content == "허용된 펌프 문서"


def test_retriever_without_permissions_returns_empty(connection):
    store = PgVectorStore(connection)

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding(
            {"질문": [1.0, 0.0, 0.0]}
        ),
    )

    results = retriever.retrieve_for_member(
        query="질문",
        organization_id=unique_id(),
        complex_id=unique_id(),
        member_id=unique_id(),
        role="TECHNICIAN",
    )

    assert results == []