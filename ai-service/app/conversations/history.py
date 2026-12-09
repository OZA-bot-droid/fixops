"""DB 메시지를 Agent 대화 이력으로 변환. 대화 이력의 토큰 예산 관리"""

import tiktoken

from app.schemas.chat import ChatTurn


def build_conversation_history(
    messages: list[dict],
) -> list[ChatTurn]:
    history = []

    for item in messages:
        content = item["content"]
        sources = [source for source in (item.get("sources") or [])
                   if source.get("kind") not in ("document_listing", "inventory_read", "asset_read",
                                                 "workorder_read", "workorder_item_read", "workorder_my_read", "booking_availability_read")]

        if item["role"] == "assistant" and sources:
            references = []

            for source in sources[:10]:
                references.append(
                    f"문서 ID: {source['document_id']}, "
                    f"파일명: {source['filename']}, "
                    f"페이지: {source['page_number']}"
                )

            reference_text = (
                "\n\n[이전 응답에서 검색된 문서 출처]\n"
                + "\n".join(references)
            )

            # ChatTurn.content의 4000자 제한 준수
            reference_text = reference_text[:500]
            content = content[: 4000 - len(reference_text)]
            content += reference_text

        history.append(
            ChatTurn(
                role=item["role"],
                content=content[:4000],
            )
        )

    return history


def _get_token_encoding(model_name: str):
    """모델 이름에 맞는 토크나이저를 반환"""
    try:
        return tiktoken.encoding_for_model(model_name)
    except KeyError:
        return tiktoken.get_encoding("o200k_base")


def _count_turn_tokens(
    turn: ChatTurn,
    encoding,
) -> int:
    """메시지 내용과 역할 구분용 토큰을 추정"""
    return len(encoding.encode(turn.content, disallowed_special=())) + 8


def trim_history_by_tokens(
    history: list[ChatTurn],
    *,
    token_budget: int,
    model_name: str,
) -> list[ChatTurn]:
    """완전한 대화 쌍을 유지하며 오래된 이력 제외"""

    if token_budget <= 0:
        raise ValueError("Token budget must be positive")

    encoding = _get_token_encoding(model_name)

    # 완전한 user -> assistant 쌍만 대상으로 한다.
    # 정상적인 저장 구조에서는 항상 쌍으로 저장된다.
    pairs: list[tuple[ChatTurn, ChatTurn]] = []
    index = 0

    while index + 1 < len(history):
        first = history[index]
        second = history[index + 1]

        if first.role == "user" and second.role == "assistant":
            pairs.append((first, second))
            index += 2
        else:
            # 비정상 이력은 다음 메시지부터 다시 확인
            index += 1

    selected_pairs: list[tuple[ChatTurn, ChatTurn]] = []
    used_tokens = 0

    for user_turn, assistant_turn in reversed(pairs):
        pair_tokens = (
            _count_turn_tokens(user_turn, encoding)
            + _count_turn_tokens(assistant_turn, encoding)
        )

        if used_tokens + pair_tokens > token_budget:
            break

        selected_pairs.append(
            (user_turn, assistant_turn)
        )
        used_tokens += pair_tokens

    selected_pairs.reverse()

    return [
        turn
        for pair in selected_pairs
        for turn in pair
    ]


def count_history_tokens(
    history: list[ChatTurn],
    *,
    model_name: str,
) -> int:
    """현재 선택한 대화 이력의 예상 토큰 수"""
    encoding = _get_token_encoding(model_name)

    return sum(
        _count_turn_tokens(turn, encoding)
        for turn in history
    )


def history_search_terms(query: str) -> list[str]:
    """Extract bounded literal terms, including Korean words."""
    import re

    return list(dict.fromkeys(
        term for term in re.findall(r"[^\W_]+", query.lower())
        if len(term) >= 2
    ))[:8]


def allocate_history_budget(total: int, has_older: bool) -> tuple[int, int, int]:
    """Reserve bounded space for long-term context without starving recent turns."""
    if total <= 0:
        raise ValueError("Token budget must be positive")
    if not has_older:
        return total, 0, 0

    summary = min(1000, total // 5)
    search = min(1500, total // 4)
    return total - summary - search, search, summary


def selected_history_sources(messages: list[dict], history: list[ChatTurn]) -> list[dict]:
    """History trimming retains a suffix of complete ACL-filtered pairs."""
    sources = []
    for message in (messages[-len(history):] if history else []):
        if message["role"] == "assistant":
            for source in message.get("sources") or []:
                if source not in sources:
                    sources.append(source)

    return sources
