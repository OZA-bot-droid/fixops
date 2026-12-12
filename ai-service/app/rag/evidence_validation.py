"""Hybrid Search에서 키워드 기반 검색 근거의 채택 여부를 검증."""

import math

from app.rag.keyword_search import (
    extract_identifiers,
    extract_keywords,
)
from app.rag.vector_search import SearchResult


def _chunk_key(
    result: SearchResult,
) -> tuple[int, int, int]:
    """동일한 문서 Chunk를 구분하기 위한 식별자를 반환."""
    chunk = result.chunk

    return (
        chunk.document_id,
        chunk.page_number,
        chunk.chunk_index,
    )


def filter_keyword_evidence(
    *,
    query: str,
    vector_results: list[SearchResult],
    keyword_results: list[SearchResult],
) -> list[SearchResult]:
    """관련성이 낮은 키워드 단독 검색 결과를 제외."""
    query_identifiers = extract_identifiers(query)
    query_keywords = set(extract_keywords(query))

    # 기존 코사인 유사도 기준을 통과한 Chunk 식별자
    vector_keys = {
        _chunk_key(result)
        for result in vector_results
    }

    validated = []

    for result in keyword_results:
        # 유효하지 않은 Full Text Search 점수 제외
        if not math.isfinite(result.score) or result.score <= 0:
            continue

        # 의미 기반 검색에서도 채택된 결과는 유지
        if _chunk_key(result) in vector_keys:
            validated.append(result)
            continue

        content = result.chunk.content

        # 기술 식별자가 포함된 질문은 정확한 식별자 일치 확인
        if query_identifiers:
            content_identifiers = extract_identifiers(content)

            if query_identifiers & content_identifiers:
                validated.append(result)

            continue

        # 일반 질문에서는 일치하는 검색어 개수를 확인
        content_keywords = set(
            extract_keywords(content, limit=None)
        )

        matched_keywords = (
            query_keywords & content_keywords
        )

        required_matches = min(2, len(query_keywords))

        if required_matches and len(matched_keywords) >= required_matches:
            validated.append(result)

    return validated
