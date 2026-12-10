from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import MagicMock, Mock

import pytest
from fastapi import HTTPException

from app.api.routes import documents
from app.documents import service as document_service


def setup_database(monkeypatch, manageable=True):
    """가짜 DB 연결 및 문서 접근 확인 구성."""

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

    monkeypatch.setattr(
        document_service.repo,
        "lock_manageable_document",
        lock,
    )

    store = MagicMock()
    store.deactivate_document.return_value = 1

    monkeypatch.setattr(
        document_service,
        "PgVectorStore",
        Mock(return_value=store),
    )

    return connection, lock, store


def document_params():
    return {
        "document_id": 100,
        "organization_id": 1,
        "complex_id": None,
        "member_id": 10,
    }


def test_deactivate_factory_document(monkeypatch):
    """허용된 FACTORY 문서를 비활성화한다."""

    _, lock, store = setup_database(monkeypatch)

    result = document_service.deactivate_pdf_document(
        **document_params()
    )

    assert result is True

    lock.assert_called_once()
    store.deactivate_document.assert_called_once_with(
        document_id=100,
        organization_id=1,
        complex_id=None,
    )


def test_unauthorized_document_not_deleted(monkeypatch):
    """문서 Grant가 없으면 삭제하지 않는다."""

    _, lock, store = setup_database(
        monkeypatch,
        manageable=False,
    )

    result = document_service.deactivate_pdf_document(
        **document_params()
    )

    assert result is False
    lock.assert_called_once()
    store.deactivate_document.assert_not_called()


def test_deactivation_conflict_raises(monkeypatch):
    """검증 이후 문서 상태가 예상과 다르면 실패한다."""

    _, _, store = setup_database(monkeypatch)

    store.deactivate_document.return_value = 0

    with pytest.raises(
        RuntimeError,
        match="Document state changed",
    ):
        document_service.deactivate_pdf_document(
            **document_params()
        )


@pytest.mark.asyncio
async def test_non_admin_cannot_delete(monkeypatch):
    """TECHNICIAN은 문서를 삭제할 수 없다."""

    auth = Mock()

    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        auth,
    )

    with pytest.raises(HTTPException) as exc:
        await documents.delete_document(
            document_id=100,
            complex_id=None,
            user=SimpleNamespace(
                member_id=10,
                organization_id=1,
                role="TECHNICIAN",
            ),
            access_token="test-token",
        )

    assert exc.value.status_code == 403
    auth.assert_not_called()


@pytest.mark.asyncio
async def test_admin_delete_missing_document(monkeypatch):
    """삭제할 수 없는 문서는 404를 반환한다."""

    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        Mock(
            return_value=None,
        ),
    )

    # 실제 authorize_rag_scope는 async 함수이므로
    # AsyncMock으로 다시 설정한다.
    from unittest.mock import AsyncMock

    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        AsyncMock(
            return_value=SimpleNamespace(
                member_id=10,
                organization_id=1,
                complex_id=None,
            ),
        ),
    )

    monkeypatch.setattr(
        documents,
        "deactivate_pdf_document",
        Mock(return_value=False),
    )

    with pytest.raises(HTTPException) as exc:
        await documents.delete_document(
            document_id=100,
            complex_id=None,
            user=SimpleNamespace(
                member_id=10,
                organization_id=1,
                role="ADMIN",
            ),
            access_token="test-token",
        )

    assert exc.value.status_code == 404
