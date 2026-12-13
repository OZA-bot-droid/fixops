from contextlib import contextmanager
from unittest.mock import MagicMock

import pytest

from app.documents import service as document_service


def upload_params():
    return {
        "pdf_bytes": b"test-pdf",
        "filename": "manual.pdf",
        "organization_id": 1,
        "complex_id": None,
        "member_id": 10,
    }


def setup_fake_connections(monkeypatch):
    """테스트용 DB 연결을 순서대로 반환한다."""

    connections = []

    @contextmanager
    def fake_connect_database():
        connection = MagicMock()

        # 중복 검사 결과 없음, 이후 document_id 생성
        connection.execute.return_value.fetchone.side_effect = [None, (100,)]

        connections.append(connection)
        yield connection

    monkeypatch.setattr(
        document_service,
        "connect_database",
        fake_connect_database,
    )

    return connections


def test_embedding_failure_does_not_persist(monkeypatch):
    """Embedding 실패 시 저장 단계에 진입하지 않는다."""

    connections = setup_fake_connections(monkeypatch)

    pipeline = MagicMock()
    pipeline.prepare.side_effect = RuntimeError(
        "Embedding unavailable"
    )

    monkeypatch.setattr(
        document_service,
        "RagIngestionPipeline",
        MagicMock(return_value=pipeline),
    )

    monkeypatch.setattr(
        document_service,
        "get_embedding_model",
        MagicMock(),
    )

    with pytest.raises(
        RuntimeError,
        match="Embedding unavailable",
    ):
        document_service.save_pdf_document(
            **upload_params()
        )

    pipeline.prepare.assert_called_once()
    pipeline.persist.assert_not_called()

    # 문서 ID 생성 연결 외에 저장 연결이 생성되지 않음
    assert len(connections) == 1


def test_persist_failure_skips_grant(monkeypatch):
    """색인 저장 실패 시 문서 Grant를 부여하지 않는다."""

    connections = setup_fake_connections(monkeypatch)

    pipeline = MagicMock()
    pipeline.prepare.return_value = MagicMock()
    pipeline.persist.side_effect = RuntimeError(
        "Database write failed"
    )

    monkeypatch.setattr(
        document_service,
        "RagIngestionPipeline",
        MagicMock(return_value=pipeline),
    )

    monkeypatch.setattr(
        document_service,
        "get_embedding_model",
        MagicMock(),
    )

    store = MagicMock()

    monkeypatch.setattr(
        document_service,
        "PgVectorStore",
        MagicMock(return_value=store),
    )

    with pytest.raises(
        RuntimeError,
        match="Database write failed",
    ):
        document_service.save_pdf_document(
            **upload_params()
        )

    assert len(connections) == 2

    pipeline.prepare.assert_called_once()
    pipeline.persist.assert_called_once()

    # persist 실패 후 Grant 부여가 진행되지 않음
    store.grant_document_access.assert_not_called()


def test_authorization_failure_does_not_persist(
    monkeypatch,
):
    """PDF 준비 이후 권한 검증에 실패하면 저장하지 않는다."""
    from fastapi import HTTPException

    connections = setup_fake_connections(monkeypatch)

    pipeline = MagicMock()
    pipeline.prepare.return_value = MagicMock()

    monkeypatch.setattr(
        document_service,
        "RagIngestionPipeline",
        MagicMock(return_value=pipeline),
    )

    monkeypatch.setattr(
        document_service,
        "get_embedding_model",
        MagicMock(),
    )

    reauthorize = MagicMock(
        side_effect=HTTPException(
            status_code=403,
            detail="Document access denied",
        ),
    )

    with pytest.raises(HTTPException) as exc:
        document_service.save_pdf_document(
            **upload_params(),
            before_persist=reauthorize,
        )

    assert exc.value.status_code == 403

    pipeline.prepare.assert_called_once()
    reauthorize.assert_called_once_with()
    pipeline.persist.assert_not_called()

    assert len(connections) == 1
