from types import SimpleNamespace
from uuid import UUID
from contextlib import contextmanager
from unittest.mock import Mock

import pytest
from fastapi import HTTPException, Response
from app.api.routes import notification_verification as route

KEY = "fixture-key-" + "x" * 43
OP = UUID("11111111-1111-1111-1111-111111111111")


def test_read_batch_returns_only_exact_verified_identity(monkeypatch):
    monkeypatch.setattr(route, "get_settings", lambda: SimpleNamespace(ai_notification_internal_key=KEY))
    db = Mock()
    db.execute.return_value.fetchall.return_value = [(5, OP, "manual.pdf"), (99, OP, "other.pdf")]

    @contextmanager
    def connection():
        yield db

    monkeypatch.setattr(route, "connect_database", connection)
    request = route.ReadBatch(memberId=1, organizationId=2, complexId=3,
                              items=[route.ReadItem(resourceId=5, operationId=OP)])
    response = Response()
    result = route.read_document_notifications(request, response, "Bearer " + KEY)
    assert result.verified == request.items
    assert result.resourceNames == {"5": "manual.pdf"}
    assert response.headers["Cache-Control"] == "no-store"
    sql, params = db.execute.call_args.args
    assert "p.requester_member_id=%s" in sql
    assert "d.complex_id IS NOT DISTINCT FROM %s" in sql
    assert "rag_document_grants" in sql
    assert params == ([5], [OP], 1, 2, 3)


def test_wrong_key_and_duplicate_fail_before_database(monkeypatch):
    monkeypatch.setattr(route, "get_settings", lambda: SimpleNamespace(ai_notification_internal_key=KEY))
    db = Mock(side_effect=AssertionError("unexpected DB access"))
    monkeypatch.setattr(route, "connect_database", db)
    item = route.ReadItem(resourceId=5, operationId=OP)
    request = route.ReadBatch(memberId=1, organizationId=2, complexId=None, items=[item, item])
    with pytest.raises(HTTPException) as bad_key:
        route.read_document_notifications(request, Response(), "Bearer wrong")
    assert bad_key.value.status_code == 401
    with pytest.raises(HTTPException) as duplicate:
        route.read_document_notifications(request, Response(), "Bearer " + KEY)
    assert duplicate.value.status_code == 400
    db.assert_not_called()
