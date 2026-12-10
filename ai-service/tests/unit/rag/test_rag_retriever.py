from unittest.mock import Mock

import pytest

from app.rag.document_models import DocumentChunk
from app.rag.retriever import RagRetriever
from app.rag.vector_search import SearchResult
from tests.helpers.mock_embedding import MockEmbedding


def make_result() -> SearchResult:
    return SearchResult(
        chunk=DocumentChunk(
            document_id=10,
            organization_id=1,
            complex_id=2,
            filename="pump_manual.pdf",
            page_number=3,
            chunk_index=0,
            content="펌프 베어링 점검 절차",
        ),
        score=0.95,
    )


def make_retriever():
    store = Mock()

    model = MockEmbedding(
        {
            "펌프 점검": [1.0, 0.0, 0.0],
        }
    )

    model.model_name = "text-embedding-3-small"

    retriever = RagRetriever(
        store=store,
        embedding_model=model,
    )

    return retriever, store


def test_retrieve_calls_authorized_search():
    retriever, store = make_retriever()
    store.search_for_member.return_value = [make_result()]

    results = retriever.retrieve_for_member(
        query="펌프 점검",
        organization_id=1,
        complex_id=2,
        member_id=10,
        role="TECHNICIAN",
        top_k=3,
    )

    assert len(results) == 1
    assert results[0].score == 0.95

    store.search_for_member.assert_called_once_with(
        query_embedding=[1.0, 0.0, 0.0],
        embedding_model="text-embedding-3-small",
        organization_id=1,
        complex_id=2,
        member_id=10,
        role="TECHNICIAN",
        top_k=3,
    )


def test_empty_permissions_return_no_results():
    retriever, store = make_retriever()
    store.search_for_member.return_value = []

    results = retriever.retrieve_for_member(
        query="펌프 점검", organization_id=1, complex_id=2,
        member_id=10, role="TECHNICIAN",
    )

    assert results == []
    store.search_for_member.assert_called_once_with(
        query_embedding=[1.0, 0.0, 0.0],
        embedding_model="text-embedding-3-small",
        member_id=10, organization_id=1, complex_id=2,
        role="TECHNICIAN", top_k=3,
    )


def test_empty_query_is_rejected():
    retriever, store = make_retriever()

    with pytest.raises(ValueError):
        retriever.retrieve_for_member(
            query="   ",
            organization_id=1,
            complex_id=2,
            member_id=10,
        role="TECHNICIAN",
        )

    store.search_for_member.assert_not_called()


def test_search_returns_source_information():
    retriever, store = make_retriever()
    store.search_for_member.return_value = [make_result()]

    results = retriever.retrieve_for_member(
        query="펌프 점검",
        organization_id=1,
        complex_id=2,
        member_id=10,
        role="TECHNICIAN",
    )

    chunk = results[0].chunk

    assert chunk.document_id == 10
    assert chunk.filename == "pump_manual.pdf"
    assert chunk.page_number == 3
    assert chunk.content == "펌프 베어링 점검 절차"