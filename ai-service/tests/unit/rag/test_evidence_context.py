from app.rag.document_models import DocumentChunk
from app.rag.evidence_context import build_evidence_context
from app.rag.vector_search import SearchResult


def evidence(document_id, content, score):
    return SearchResult(
        chunk=DocumentChunk(
            document_id=document_id, organization_id=1, complex_id=2,
            filename="manual.pdf", page_number=1, chunk_index=0,
            content=content,
        ),
        score=score,
    )


def test_evidence_order_and_duplicates():
    strong = evidence(1, "pump", 0.9)
    weak = evidence(2, "valve", 0.4)
    sections, sources = build_evidence_context([weak, strong, strong])
    assert len(sections) == 2
    assert "pump" in sections[0]
    assert [source["document_id"] for source in sources] == [1, 2]


def test_budget_and_sources_match():
    sections, sources = build_evidence_context(
        [evidence(1, "a" * 500, 0.9), evidence(2, "b", 0.5)],
        max_chars=100,
    )
    assert len("\n\n".join(sections)) <= 100
    assert len(sections) == 1
    assert [source["document_id"] for source in sources] == [1]


def test_empty_evidence():
    assert build_evidence_context([]) == ([], [])
