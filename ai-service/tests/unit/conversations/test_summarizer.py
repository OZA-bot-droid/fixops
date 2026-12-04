from app.conversations.summarizer import build_older_summary
from app.conversations.history import count_history_tokens


def test_summary_is_bounded_and_preserves_roles():
    messages = [
        {"role": "user", "content": "pump " * 100},
        {"role": "assistant", "content": "valve " * 100},
    ] * 20
    result = build_older_summary(messages, token_budget=300, model_name="gpt-4o")
    assert [turn.role for turn in result] == ["user", "assistant"]
    assert count_history_tokens(result, model_name="gpt-4o") <= 300


def test_summary_empty_or_no_budget():
    assert build_older_summary([], token_budget=100, model_name="gpt-4o") == []
    assert build_older_summary([], token_budget=0, model_name="gpt-4o") == []
