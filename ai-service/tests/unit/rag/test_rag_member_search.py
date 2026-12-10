from contextlib import contextmanager
from unittest.mock import Mock

import pytest

from app.rag import retriever
from app.rag.document_models import DocumentChunk
from app.rag.vector_search import SearchResult


@pytest.mark.parametrize("role, complex_id", [
    ("ADMIN", None),
    ("TECHNICIAN", 3),
])
def test_member_search_connection_lifecycle(monkeypatch, role, complex_id):
    events = []
    connection = object()
    embedding = [0.1, 0.2]
    chunk = DocumentChunk(
        document_id=1, organization_id=2, complex_id=complex_id,
        filename="manual.pdf", page_number=1, chunk_index=0, content="pump",
    )
    strong = SearchResult(chunk=chunk, score=0.8)
    boundary = SearchResult(chunk=chunk, score=0.3)
    weak = SearchResult(chunk=chunk, score=0.29)

    def embed(query):
        events.append("embed")
        assert query == "pump"
        return embedding

    @contextmanager
    def connect():
        events.append("acquire")
        try:
            yield connection
        finally:
            events.append("release")

    def search(**kwargs):
        events.append("search")
        assert kwargs == {
            "query_embedding": embedding,
            "embedding_model": "text-embedding-3-small",
            "member_id": 1,
            "organization_id": 2,
            "complex_id": complex_id,
            "role": role,
            "top_k": 3,
        }
        return [strong, boundary, weak]

    original_filter = retriever.filter_relevant_results

    def filter_results(results, *, min_score):
        events.append("filter")
        return original_filter(results, min_score=min_score)

    store = Mock()
    store.search_for_member.side_effect = search
    factory = Mock(return_value=store)
    monkeypatch.setattr(retriever, "get_embedding_model", lambda: Mock(embed_query=embed, model_name="text-embedding-3-small"))
    monkeypatch.setattr(retriever, "connect_database", connect)
    monkeypatch.setattr(retriever, "PgVectorStore", factory)
    monkeypatch.setattr(retriever, "filter_relevant_results", filter_results)

    results = retriever.retrieve_member_evidence(
        query="pump", member_id=1, organization_id=2,
        complex_id=complex_id, role=role, top_k=3, min_score=0.3,
    )

    assert results == [strong, boundary]
    assert events == ["embed", "acquire", "search", "release", "filter"]
    factory.assert_called_once_with(connection)


@pytest.mark.parametrize("override", [
    {"role": "USER"},
    {"role": "PLATFORM_ADMIN"},
    {"query": " "},
    {"query": None},
    {"member_id": 0},
    {"organization_id": True},
    {"complex_id": -1},
    {"top_k": 0},
])
def test_invalid_search_rejected_before_external_calls(monkeypatch, override):
    model = Mock()
    connect = Mock()
    monkeypatch.setattr(retriever, "get_embedding_model", model)
    monkeypatch.setattr(retriever, "connect_database", connect)
    params = dict(
        query="pump", member_id=1, organization_id=2,
        complex_id=3, role="ADMIN", top_k=3, min_score=0.3,
    )
    params.update(override)

    with pytest.raises(ValueError):
        retriever.retrieve_member_evidence(**params)

    model.assert_not_called()
    connect.assert_not_called()
