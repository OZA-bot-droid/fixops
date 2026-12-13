"""DB에 저장된 메시지를 Agent의 대화 이력으로 변환하고 Token Budget을 관리"""

import re

import tiktoken

from app.schemas.chat import ChatTurn


def build_conversation_history(
    messages: list[dict],
) -> list[ChatTurn]:
    """DB 메시지와 Source 정보를 Agent가 사용할 ChatTurn 목록으로 변환"""
    history = []

    for item in messages:
        content = item["content"]

        # 내부 접근 권한 의존성을 제외한 일반 문서 검색 Source만 추출
        sources = [
            source
            for source in (item.get("sources") or [])
            if source.get("kind") not in (
                "document_listing",
                "mcp",
                "access_dependencies",
                "inventory_read",
                "asset_read",
                "workorder_read",
                "workorder_item_read",
                "workorder_my_read",
                "booking_availability_read",
            )
        ]

        # MCP Tool을 통해 조회한 Source를 별도로 추출
        mcp_sources = [
            source
            for source in (item.get("sources") or [])
            if source.get("kind") == "mcp"
        ]

        if item["role"] == "assistant" and (sources or mcp_sources):
            references = []

            # 이전 답변에서 사용한 문서 Source를 최대 10개까지 추가
            for source in sources[:10]:
                references.append(
                    f"문서 ID: {source['document_id']}, "
                    f"파일명: {source['filename']}, "
                    f"페이지: {source['page_number']}"
                )

            # 최근 MCP 업무 조회 Source를 최대 5개까지 추가
            for source in mcp_sources[-5:]:
                service_name = {
                    "asset": "Asset",
                    "inventory": "Inventory",
                    "workorder": "WorkOrder",
                }[source["source_service"]]

                references.append(
                    f"{service_name} 과거 조회: "
                    f"{source['resource_id']}, "
                    f"{source['tool_name']}, "
                    f"{source['checked_at']}"
                )

            reference_text = (
                "\n\n[이전 응답의 참고 출처]\n"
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


def get_token_encoding(model_name: str):
    """LLM Model에 맞는 Tokenizer를 반환"""
    try:
        return tiktoken.encoding_for_model(model_name)

    except KeyError:
        # 등록되지 않은 Model은 기본 Encoding을 사용
        return tiktoken.get_encoding("o200k_base")


def _count_turn_tokens(
    turn: ChatTurn,
    encoding,
) -> int:
    """메시지 내용과 Role 구분에 필요한 예상 Token 수를 계산"""
    return len(encoding.encode(turn.content, disallowed_special=())) + 8


def trim_history_by_tokens(
    history: list[ChatTurn],
    *,
    token_budget: int,
    model_name: str,
) -> list[ChatTurn]:
    """완전한 대화 쌍을 유지하면서 Token Budget을 초과하는 오래된 이력을 제외"""

    if token_budget <= 0:
        raise ValueError("Token budget must be positive")

    encoding = get_token_encoding(model_name)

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

    # 가장 최근 대화 쌍부터 Token Budget 내에 포함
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

    # 선택된 대화 쌍을 원래 시간순으로 복원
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
    """선택된 전체 대화 이력의 예상 Token 수를 계산"""
    encoding = get_token_encoding(model_name)

    return sum(
        _count_turn_tokens(turn, encoding)
        for turn in history
    )


def history_search_terms(query: str) -> list[str]:
    """사용자 질문에서 이전 대화 검색에 사용할 Keyword를 최대 8개 추출"""

    return list(dict.fromkeys(
        term for term in re.findall(r"[^\W_]+", query.lower())
        if len(term) >= 2
    ))[:8]


def allocate_history_budget(total: int, has_older: bool) -> tuple[int, int, int]:
    """전체 Token Budget을 최근 대화, 과거 대화 검색 및 대화 요약에 분배"""
    if total <= 0:
        raise ValueError("Token budget must be positive")

    # 오래된 대화가 없으면 전체 Budget을 최근 대화에 할당
    if not has_older:
        return total, 0, 0

    # 과거 대화 요약 및 검색을 위한 Token Budget 확보
    summary = min(1000, total // 5)
    search = min(1500, total // 4)

    return total - summary - search, search, summary


def selected_history_sources(messages: list[dict], history: list[ChatTurn]) -> list[dict]:
    """선택된 ACL 필터링 대화 이력에 대응하는 Source를 중복 없이 반환"""
    sources = []

    # 선택된 최근 대화 이력의 길이를 기준으로 원본 메시지 범위 결정
    for message in (messages[-len(history):] if history else []):
        if message["role"] == "assistant":
            for source in message.get("sources") or []:
                if source not in sources:
                    sources.append(source)

    return sources
