from app.conversations.history import allocate_history_budget, selected_history_sources
from app.schemas.chat import ChatTurn


def test_budget_reserves_long_term_context():
    assert allocate_history_budget(6000, True) == (3500, 1500, 1000)
    assert allocate_history_budget(6000, False) == (6000, 0, 0)


def test_only_selected_suffix_sources():
    messages = [
        {"role": "user"}, {"role": "assistant", "sources": [{"document_id": 1}]},
        {"role": "user"}, {"role": "assistant", "sources": [{"document_id": 2}]},
    ]
    turns = [ChatTurn(role="user", content="q"), ChatTurn(role="assistant", content="a")]
    assert selected_history_sources(messages, turns) == [{"document_id": 2}]
    assert selected_history_sources(messages, []) == []
