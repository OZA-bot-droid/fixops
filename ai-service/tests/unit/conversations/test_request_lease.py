from contextlib import nullcontext
from unittest.mock import MagicMock
from uuid import uuid4

import pytest

from app.db.repositories import idempotency_repository as repo


@pytest.mark.parametrize("rowcount", [0, 1])
def test_renew_request_checks_owner_and_live_lease(monkeypatch, rowcount):
    connection = MagicMock()
    connection.execute.return_value.rowcount = rowcount
    monkeypatch.setattr(repo, "connect_database", lambda: nullcontext(connection))
    key, owner = uuid4(), uuid4()
    assert repo.renew_request(member_id=1, organization_id=2, operation="MESSAGE",
                              request_key=key, owner_token=owner) is bool(rowcount)
    sql, params = connection.execute.call_args.args
    assert "owner_token = %s" in sql
    assert "status = 'PROCESSING'" in sql
    assert "lease_until > clock_timestamp()" in sql
    assert params == (1, 2, "MESSAGE", key, owner)
