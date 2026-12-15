"""Vector Search와 Keyword Search의 검색 결과를 RRF 방식으로 결합."""

from app.core.validation import validate_positive_ids
from app.rag.document_models import DocumentChunk
from app.rag.vector_search import SearchResult

# 검색 순위에 따른 점수 차이를 조절하는 상수
_RRF_K = 60


def reciprocal_rank_fusion(
    *,
    vector_results: list[SearchResult],
    keyword_results: list[SearchResult],
    top_k: int = 3,
) -> list[SearchResult]:
    """검색 순위에 따라 RRF 점수를 계산하고 중복 Chunk를 제거."""

    validate_positive_ids(
        top_k,
        message="Invalid top_k",
    )

    # Chunk 식별자별 RRF 점수 및 원본 Chunk 관리
    scores: dict[tuple[int, int, int], float] = {}
    chunks: dict[tuple[int, int, int], DocumentChunk] = {}

    # 각 검색 방식의 결과를 순서대로 처리
    for results in (vector_results, keyword_results):

        # 동일 검색 결과 내 중복 점수 계산 방지
        seen: set[tuple[int, int, int]] = set()

        for rank, result in enumerate(results, start=1):
            chunk = result.chunk

            # 동일한 Chunk인지 구분하기 위한 식별자
            key = (
                chunk.document_id,
                chunk.page_number,
                chunk.chunk_index,
            )

            if key in seen:
                continue

            seen.add(key)

            # 각 검색 결과에서의 순위를 기준으로 점수 누적
            scores[key] = (
                scores.get(key, 0.0)
                + 1 / (_RRF_K + rank)
            )

            # 최초로 확인한 원본 Chunk 저장
            chunks.setdefault(key, chunk)

    # RRF 점수 기준 내림차순 정렬
    # 점수가 동일하면 Chunk 식별자를 기준으로 정렬
    ranked_keys = sorted(
        scores,
        key=lambda keys: (-scores[key], key),
    )

    # 최종 상위 top_k개의 검색 결과 반환
    return [
        SearchResult(
            chunk=chunks[key],
            score=scores[key],
        )
        for key in ranked_keys[:top_k]
    ]