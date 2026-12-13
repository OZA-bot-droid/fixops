import pytest

from app.rag.document_models import DocumentChunk
from app.rag.evidence_validation import filter_keyword_evidence
from app.rag.hybrid_search import reciprocal_rank_fusion
from app.rag.keyword_search import (
    build_keyword_query,
    extract_identifiers,
)
from app.rag.vector_search import SearchResult, filter_relevant_results


def result(score, *, chunk_index=0, content="pump"):
    return SearchResult(
        chunk=DocumentChunk(
            document_id=1,
            organization_id=1,
            complex_id=2,
            filename="manual.pdf",
            page_number=1,
            chunk_index=chunk_index,
            content=content,
        ),
        score=score,
    )


def test_filters_weak_and_nonfinite_scores_preserving_order():
    strong, boundary = result(0.8), result(0.3)
    assert filter_relevant_results([strong, boundary, result(0.29), result(float("nan")),
        result(float("inf"))], min_score=0.3) == [strong, boundary]


def test_no_relevant_results():
    assert filter_relevant_results([result(0.1)], min_score=0.3) == []


@pytest.mark.parametrize("threshold", [-1.1, 1.1, float("nan")])
def test_invalid_threshold(threshold):
    with pytest.raises(ValueError):
        filter_relevant_results([], min_score=threshold)


def test_keyword_query_normalizes_technical_identifier():
    """설비 식별자 정규화 및 중복 검색어 제거 검증."""

    query = "PUMP-001의 베어링 점검 베어링 알려줘"

    assert extract_identifiers(query) == {"pump-001"}

    assert build_keyword_query(query) == (
        '"pump-001" OR "베어링" OR "점검"'
    )


def test_keyword_evidence_requires_matching_identifier():
    """키워드 단독 검색 결과의 설비 식별자 일치를 검증."""

    matching = result(
        0.5,
        chunk_index=0,
        content="PUMP-001 베어링 점검",
    )

    unrelated = result(
        0.9,
        chunk_index=1,
        content="PUMP-002 베어링 점검",
    )

    results = filter_keyword_evidence(
        query="PUMP-001의 점검 방법",
        vector_results=[],
        keyword_results=[unrelated, matching],
    )

    assert results == [matching]


def test_keyword_evidence_filters_weak_keyword_matches():
    """검색어 일치 및 Vector Search 중복 근거를 검증."""

    matching = result(
        0.5,
        chunk_index=0,
        content="pump bearing maintenance",
    )

    unrelated = result(
        0.8,
        chunk_index=1,
        content="pump inspection",
    )

    vector_match = result(
        0.5,
        chunk_index=2,
        content="motor maintenance",
    )

    invalid_score = result(
        float("nan"),
        chunk_index=3,
        content="pump bearing",
    )

    results = filter_keyword_evidence(
        query="pump bearing",
        vector_results=[vector_match],
        keyword_results=[
            matching,
            unrelated,
            vector_match,
            invalid_score,
        ],
    )

    assert results == [matching, vector_match]


def test_rrf_removes_duplicates_and_limits_results():
    """동일 Chunk의 중복 점수 계산 및 반환을 방지."""

    shared = result(0.8, chunk_index=0)
    vector_only = result(0.7, chunk_index=1)
    keyword_only = result(0.6, chunk_index=2)

    results = reciprocal_rank_fusion(
        vector_results=[
            shared,
            shared,
            vector_only,
        ],
        keyword_results=[
            shared,
            keyword_only,
        ],
        top_k=2,
    )

    assert [item.chunk for item in results] == [
        shared.chunk,
        keyword_only.chunk,
    ]

    assert results[0].score == pytest.approx(2 / 61)
    assert results[1].score == pytest.approx(1 / 62)
