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
def test_member_search_connection_lifecycle(
    monkeypatch,
    role,
    complex_id,
):
    """Hybrid Search의 DB 연결 생명주기와 검색 결과를 검증."""

    events = []
    connection = object()
    embedding = [0.1, 0.2]

    def make_result(chunk_index, score, content):
        return SearchResult(
            chunk=DocumentChunk(
                document_id=1,
                organization_id=2,
                complex_id=complex_id,
                filename="manual.pdf",
                page_number=1,
                chunk_index=chunk_index,
                content=content,
            ),
            score=score,
        )

    strong = make_result(0, 0.8, "pump maintenance")
    boundary = make_result(1, 0.3, "motor inspection")
    weak = make_result(2, 0.29, "bearing inspection")
    keyword_only = make_result(3, 0.5, "pump replacement")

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

    def vector_search(**kwargs):
        events.append("vector_search")

        assert kwargs == {
            "query_embedding": embedding,
            "embedding_model": "text-embedding-3-small",
            "member_id": 1,
            "organization_id": 2,
            "complex_id": complex_id,
            "role": role,
            "top_k": 10,
        }

        return [strong, boundary, weak]

    def keyword_search(**kwargs):
        events.append("keyword_search")

        assert kwargs == {
            "query": "pump",
            "embedding_model": "text-embedding-3-small",
            "embedding_dimension": len(embedding),
            "member_id": 1,
            "organization_id": 2,
            "complex_id": complex_id,
            "role": role,
            "top_k": 10,
        }

        return [strong, keyword_only]

    original_filter = retriever.filter_relevant_results

    def filter_results(results, *, min_score):
        events.append("filter")
        return original_filter(
            results,
            min_score=min_score,
        )

    store = Mock()
    store.search_for_member.side_effect = vector_search
    store.search_keywords_for_member.side_effect = keyword_search

    factory = Mock(return_value=store)

    monkeypatch.setattr(
        retriever,
        "get_embedding_model",
        lambda: Mock(
            embed_query=embed,
            model_name="text-embedding-3-small",
        ),
    )

    monkeypatch.setattr(
        retriever,
        "connect_database",
        connect,
    )

    monkeypatch.setattr(
        retriever,
        "PgVectorStore",
        factory,
    )

    monkeypatch.setattr(
        retriever,
        "filter_relevant_results",
        filter_results,
    )

    results = retriever.retrieve_member_evidence(
        query="pump",
        member_id=1,
        organization_id=2,
        complex_id=complex_id,
        role=role,
        top_k=3,
        min_score=0.3,
    )

    # RRF 결합 및 중복 제거 결과 검증
    assert [result.chunk for result in results] == [
        strong.chunk,
        boundary.chunk,
        keyword_only.chunk,
    ]

    assert results[0].score == pytest.approx(2 / 61)
    assert results[1].score == pytest.approx(1 / 62)
    assert results[2].score == pytest.approx(1 / 62)

    # 외부 Embedding 호출 이후 DB 연결 획득
    # 두 검색을 동일 Connection에서 실행
    # Connection 반환 이후 검색 결과 필터링
    assert events == [
        "embed",
        "acquire",
        "vector_search",
        "keyword_search",
        "release",
        "filter",
    ]

    factory.assert_called_once_with(connection)
    store.search_for_member.assert_called_once()
    store.search_keywords_for_member.assert_called_once()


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
    params = {
        "query": "pump", "member_id": 1, "organization_id": 2,
        "complex_id": 3, "role": "ADMIN", "top_k": 3, "min_score": 0.3,
    }
    params.update(override)

    with pytest.raises(ValueError):
        retriever.retrieve_member_evidence(**params)

    model.assert_not_called()
    connect.assert_not_called()
