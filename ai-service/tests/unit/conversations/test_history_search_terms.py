from app.conversations.history import history_search_terms


def test_history_terms_support_korean_and_deduplicate():
    assert history_search_terms("펌프 PUMP 펌프 %_") == ["펌프", "pump"]


def test_history_terms_are_bounded():
    assert len(history_search_terms("aa bb cc dd ee ff gg hh ii")) == 8


def test_empty_history_terms():
    assert history_search_terms("?! % _") == []
