"""Full Text Search에 사용할 검색어를 정규화하고 검색 조건을 생성."""

import re


# 검색과 직접적인 관련성이 낮은 질문 표현
_STOP_WORDS = frozenset({
    "알려줘",
    "알려주세요",
    "설명해줘",
    "설명해주세요",
    "무엇인가요",
    "뭔가요",
    "어떻게",
    "해주세요",
    "해줘",
    "대해서",
    "대한",
    "관련",
    "좀",
})


# 영문, 숫자, 한글 및 하이픈이 포함된 기술 용어 추출
_KEYWORD_PATTERN = re.compile(
    r"[A-Za-z0-9가-힣]+(?:[-_][A-Za-z0-9가-힣]+)*"
)

MAX_KEYWORDS = 16

# 영문과 숫자가 포함된 하이픈 또는 언더스코어 기반 기술 식별자
_IDENTIFIER_PATTERN = re.compile(
    r"(?<![A-Za-z0-9_-])"
    r"(?=[A-Za-z0-9_-]*[A-Za-z])"
    r"(?=[A-Za-z0-9_-]*[0-9])"
    r"[A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+"
    r"(?![A-Za-z0-9_-])"
)


def extract_identifiers(text: str) -> set[str]:
    """텍스트에서 설비 코드 등의 기술 식별자를 추출."""
    return {
        match.group().lower()
        for match in _IDENTIFIER_PATTERN.finditer(text)
    }


def extract_keywords(
    query: str,
    *,
    limit: int | None = MAX_KEYWORDS,
) -> list[str]:
    """검색어를 정규화하고 불용어 및 중복 검색어를 제거."""
    if not isinstance(query, str):
        raise ValueError("Invalid keyword query")

    # 기술 식별자와 뒤에 붙은 한글 조사를 분리
    normalized = _IDENTIFIER_PATTERN.sub(
        lambda match: f" {match.group()} ",
        query.lower(),
    )

    keywords = []

    for token in _KEYWORD_PATTERN.findall(normalized):
        if token in _STOP_WORDS:
            continue

        if len(token) < 2:
            continue

        if token not in keywords:
            keywords.append(token)

        if len(keywords) >= MAX_KEYWORDS:
            break

        if limit is not None and len(keywords) >= limit:
            break

    return keywords


def build_keyword_query(query: str) -> str:
    """검색어를 OR 기반 Full Text Search 조건으로 변환."""
    return " OR ".join(
        f'"{keyword}"'
        for keyword in extract_keywords(query)
    )
