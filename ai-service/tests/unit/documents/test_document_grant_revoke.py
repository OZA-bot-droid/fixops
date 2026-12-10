from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock, Mock

import pytest
from fastapi import HTTPException

from app.api.routes import documents
from app.documents import service as document_service


def setup_database(monkeypatch, manageable=True, revoked=True):
    connection = MagicMock()

    @contextmanager
    def fake_connect_database():
        yield connection

    monkeypatch.setattr(
        document_service,
        "connect_database",
        fake_connect_database,
    )

    lock = Mock(return_value=manageable)
    revoke = Mock(return_value=revoked)

    monkeypatch.setattr(
        document_service.repo,
        "lock_manageable_document",
        lock,
    )
    monkeypatch.setattr(
        document_service.repo,
        "revoke_document_grant",
        revoke,
    )

    return connection, lock, revoke


def make_params():
    return {
        "document_id": 100,
        "organization_id": 1,
        "complex_id": None,
        "actor_member_id": 10,
        "target_member_id": 20,
    }


def test_grant_revoke_success(monkeypatch):
    connection, lock, revoke = setup_database(monkeypatch)

    result = document_service.revoke_pdf_document_grant(
        **make_params()
    )

    assert result is True

    lock.assert_called_once_with(
        connection,
        document_id=100,
        organization_id=1,
        complex_id=None,
        member_id=10,
    )

    revoke.assert_called_once_with(
        connection,
        document_id=100,
        target_member_id=20,
    )


def test_unauthorized_document_skips_revoke(monkeypatch):
    _, _, revoke = setup_database(
        monkeypatch,
        manageable=False,
    )

    result = document_service.revoke_pdf_document_grant(
        **make_params()
    )

    assert result is False
    revoke.assert_not_called()


def test_self_revoke_targets_only_own_grant(monkeypatch):
    connection, lock, revoke = setup_database(monkeypatch)
    params = make_params()
    params["target_member_id"] = 10

    assert document_service.revoke_pdf_document_grant(**params) is True
    lock.assert_called_once_with(
        connection, document_id=100, organization_id=1,
        complex_id=None, member_id=10,
    )
    revoke.assert_called_once_with(
        connection, document_id=100, target_member_id=10,
    )


def test_repository_revoke_targets_one_grant():
    from app.db.repositories.document_repository import (
        revoke_document_grant,
    )

    connection = MagicMock()
    connection.execute.return_value.rowcount = 1

    result = revoke_document_grant(
        connection,
        document_id=100,
        target_member_id=20,
    )

    assert result is True

    sql, params = connection.execute.call_args.args

    assert "DELETE FROM rag_document_grants" in sql
    assert "document_id = %s" in sql
    assert "member_id = %s" in sql
    assert params == (100, 20)


@pytest.mark.asyncio
async def test_technician_cannot_revoke(monkeypatch):
    authorize = AsyncMock()

    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        authorize,
    )

    with pytest.raises(HTTPException) as exc:
        await documents.revoke_document_grant(
            document_id=100,
            member_id=20,
            complex_id=None,
            user=SimpleNamespace(
                member_id=10,
                organization_id=1,
                role="TECHNICIAN",
            ),
            access_token="test-token",
        )

    assert exc.value.status_code == 403
    authorize.assert_not_awaited()


@pytest.mark.asyncio
async def test_missing_grant_returns_404(monkeypatch):
    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        AsyncMock(
            return_value=SimpleNamespace(
                member_id=10,
                organization_id=1,
                complex_id=None,
            )
        ),
    )

    monkeypatch.setattr(
        documents,
        "revoke_pdf_document_grant",
        Mock(return_value=False),
    )

    with pytest.raises(HTTPException) as exc:
        await documents.revoke_document_grant(
            document_id=100,
            member_id=20,
            complex_id=None,
            user=SimpleNamespace(
                member_id=10,
                organization_id=1,
                role="ADMIN",
            ),
            access_token="test-token",
        )

    assert exc.value.status_code == 404
