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


def build_keyword_query(query: str) -> str:
    """검색어를 추출하고 OR 기반 Full Text Search 조건으로 변환."""

    if not isinstance(query, str):
        raise ValueError("Invalid keyword query")

    keywords = []

    for token in _KEYWORD_PATTERN.findall(query.lower()):
        if token in _STOP_WORDS:
            continue

        if len(token) < 2:
            continue

        if token not in keywords:
            keywords.append(token)

        if len(keywords) >= MAX_KEYWORDS:
            break

    return " OR ".join(
        f'"{keyword}"'
        for keyword in keywords
    )
