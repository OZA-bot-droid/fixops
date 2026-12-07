import pytest

from app.rag.vector_search import SearchResult, filter_relevant_results
from app.rag.document_models import DocumentChunk


def result(score):
    return SearchResult(chunk=DocumentChunk(document_id=1, organization_id=1,
        complex_id=2, filename="manual.pdf", page_number=1, chunk_index=0,
        content="pump"), score=score)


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
