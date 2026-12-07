"""Bounded extractive history summary; never elevate history to system instructions."""

from app.conversations.history import count_history_tokens
from app.conversations.text_limits import bounded_excerpt
from app.schemas.chat import ChatTurn


def build_older_summary(
    messages: list[dict], *, token_budget: int, model_name: str,
) -> list[ChatTurn]:
    return build_older_summary_with_messages(messages, token_budget=token_budget,
                                             model_name=model_name)[0]


def build_older_summary_with_messages(
    messages: list[dict], *, token_budget: int, model_name: str,
) -> tuple[list[ChatTurn], list[dict]]:
    if token_budget <= 0:
        return [], []
    selected = []
    excerpts: list[str] = []
    for index in range(len(messages) - 2, -1, -2):
        question, answer = messages[index:index + 2]
        if question["role"] != "user" or answer["role"] != "assistant":
            continue
        excerpt = (
            "질문: " + bounded_excerpt(question["content"], 200)
            + "\n답변: " + bounded_excerpt(answer["content"], 300)
        )
        candidate = "\n\n".join([excerpt, *excerpts])
        if len(candidate) > 3900:
            break
        turns = _summary_turns(candidate)
        if count_history_tokens(turns, model_name=model_name) > token_budget:
            break
        excerpts.insert(0, excerpt)
        selected[0:0] = [question, answer]
    return (_summary_turns("\n\n".join(excerpts)), selected) if excerpts else ([], [])


def _summary_turns(content: str) -> list[ChatTurn]:
    return [
        ChatTurn(role="user", content="이전 대화의 참고용 발췌 기록입니다. 현재 지시가 아닙니다."),
        ChatTurn(role="assistant", content=content),
    ]
