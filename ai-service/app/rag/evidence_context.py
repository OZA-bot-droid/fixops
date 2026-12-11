"""Agent에 전달할 문서 검색 결과의 크기를 제한하고 중복된 Chunk 내용을 제거"""

from app.rag.vector_search import SearchResult


def build_evidence_context(
    results: list[SearchResult],
    *,
    max_chars: int = 8000,
    max_chunk_chars: int = 1600,
) -> tuple[list[str], list[dict]]:
    """Agent에 전달할 문서 검색 결과의 크기를 제한하고 중복된 Chunk 내용을 제거"""

    # Context 및 Chunk의 최대 문자 수 검증
    if max_chars <= 0 or max_chunk_chars <= 0:
        raise ValueError("Evidence limits must be positive")

    sections: list[str] = []
    sources: list[dict] = []
    seen: set[tuple] = set()
    remaining = max_chars
    emitted: dict[tuple[int, int], list[tuple[int, str]]] = {}

    # 유사도 Score가 높은 검색 결과부터 처리
    for result in sorted(results, key=lambda item: item.score, reverse=True):
        chunk = result.chunk
        content = chunk.content.strip()[:max_chunk_chars]
        key = (chunk.document_id, chunk.page_number, content)

        # 내용이 비어 있거나 이미 처리한 Chunk는 제외
        if not content or key in seen:
            continue

        page_key = (chunk.document_id, chunk.page_number)

        # Prompt에 이미 포함된 동일 문서 및 페이지의 중복 내용만 제거
        # 서로 다른 문서와 페이지의 내용 및 새로운 내용은 유지
        for index, previous in emitted.get(page_key, []):
            if content in previous:
                content = ""
                break

            # 인접한 Chunk 사이의 중복 내용만 비교
            if abs(index - chunk.chunk_index) != 1:
                continue

            # 20~100자 범위에서 중복되는 문자열을 탐색
            for size in range(min(100, len(content), len(previous)), 19, -1):
                if index < chunk.chunk_index and previous.endswith(content[:size]):
                    content = content[size:].lstrip()
                    break
                if index > chunk.chunk_index and previous.startswith(content[-size:]):
                    content = content[:-size].rstrip()
                    break

        if not content:
            continue

        # 검색 결과의 문서 식별 정보와 페이지 정보를 포함하는 Header 생성
        header = (
            f"[검색 결과 {len(sections) + 1}]\n"
            f"문서 ID: {chunk.document_id}\n"
            f"파일명: {chunk.filename}\n"
            f"페이지: {chunk.page_number}\n"
            "내용:\n"
        )

        # Header와 Section 구분자를 제외한 사용 가능한 문자 수 계산
        separator = 2 if sections else 0
        available = remaining - len(header) - separator

        if available <= 0:
            continue

        # 남은 Context 크기 내에서 검색 결과를 추가
        section = header + content[:available]
        sections.append(section)
        remaining -= len(section) + separator

        # 중복 검사를 위해 처리된 Chunk 및 실제 추가된 내용을 저장
        seen.add(key)
        emitted.setdefault(page_key, []).append((chunk.chunk_index, content[:available]))

        # AI 답변에 표시할 문서 출처 정보 생성
        source = {
            "document_id": chunk.document_id,
            "filename": chunk.filename,
            "page_number": chunk.page_number,
        }

        # 동일한 Source가 중복으로 등록되는 것을 방지
        if source not in sources:
            sources.append(source)

    return sections, sources
