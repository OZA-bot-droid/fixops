"""Bound and deduplicate document evidence before exposing it to the Agent."""

from app.rag.vector_search import SearchResult


def build_evidence_context(
    results: list[SearchResult],
    *,
    max_chars: int = 8000,
    max_chunk_chars: int = 1600,
) -> tuple[list[str], list[dict]]:
    if max_chars <= 0 or max_chunk_chars <= 0:
        raise ValueError("Evidence limits must be positive")

    sections: list[str] = []
    sources: list[dict] = []
    seen: set[tuple] = set()
    remaining = max_chars

    for result in sorted(results, key=lambda item: item.score, reverse=True):
        chunk = result.chunk
        content = chunk.content.strip()[:max_chunk_chars]
        key = (chunk.document_id, chunk.page_number, content)
        if not content or key in seen:
            continue

        header = (
            f"[검색 결과 {len(sections) + 1}]\n"
            f"문서 ID: {chunk.document_id}\n"
            f"파일명: {chunk.filename}\n"
            f"페이지: {chunk.page_number}\n"
            "내용:\n"
        )
        separator = 2 if sections else 0
        available = remaining - len(header) - separator
        if available <= 0:
            continue

        section = header + content[:available]
        sections.append(section)
        remaining -= len(section) + separator
        seen.add(key)
        source = {
            "document_id": chunk.document_id,
            "filename": chunk.filename,
            "page_number": chunk.page_number,
        }
        if source not in sources:
            sources.append(source)

    return sections, sources
