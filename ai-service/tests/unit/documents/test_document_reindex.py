from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock, Mock

import pytest
from fastapi import HTTPException

from app.api.routes import documents
from app.documents import service


@pytest.fixture
def environment(monkeypatch):
    connection = MagicMock()
    connection.execute.return_value.rowcount = 1

    @contextmanager
    def fake_connect():
        yield connection

    monkeypatch.setattr(
        service, "connect_database", fake_connect
    )

    chunks = Mock(
        side_effect=[
            [(1, "펌프 점검"), (2, "모터 점검")],
            [(1, "펌프 점검"), (2, "모터 점검")],
        ]
    )
    lock = Mock(return_value=True)

    monkeypatch.setattr(
        service.repo, "list_reindexable_chunks", chunks
    )
    monkeypatch.setattr(
        service.repo, "lock_manageable_document", lock
    )

    embedding = Mock()
    embedding.embed_documents.return_value = [
        [1.0, 0.0, 0.0],
        [0.0, 1.0, 0.0],
    ]

    monkeypatch.setattr(
        service,
        "get_embedding_model",
        Mock(return_value=embedding),
    )

    return connection, chunks, lock, embedding


def params():
    return {
        "document_id": 100,
        "organization_id": 1,
        "complex_id": None,
        "member_id": 10,
    }


def test_factory_document_reindex(environment):
    connection, chunks, lock, embedding = environment

    result = service.reindex_pdf_document(**params())

    assert result == {
        "document_id": 100,
        "chunk_count": 2,
        "embedding_dimension": 3,
    }

    embedding.embed_documents.assert_called_once_with(
        ["펌프 점검", "모터 점검"]
    )

    assert chunks.call_count == 2
    lock.assert_called_once()
    assert connection.execute.call_count == 2


def test_missing_document_does_not_embed(environment):
    connection, chunks, lock, embedding = environment
    chunks.side_effect = None
    chunks.return_value = []

    result = service.reindex_pdf_document(**params())

    assert result is None
    embedding.embed_documents.assert_not_called()
    lock.assert_not_called()
    connection.execute.assert_not_called()


def test_changed_chunks_are_not_updated(environment):
    connection, chunks, _, embedding = environment

    # 기존 문서의 Chunk 1개
    # 재색인 도중 내용이 변경된 상황을 재현
    chunks.side_effect = [
        [(1, "기존 Chunk")],
        [(1, "변경된 Chunk")],
    ]

    # 기존 Chunk 개수에 맞춰 Embedding도 1개 반환
    embedding.embed_documents.return_value = [
        [1.0, 0.0, 0.0],
    ]

    with pytest.raises(
        service.DocumentReindexConflict,
        match="Document chunks changed during reindex",
    ):
        service.reindex_pdf_document(**params())

    # 문서가 변경되었으므로 DB 갱신은 발생하지 않아야 함
    connection.execute.assert_not_called()

    embedding.embed_documents.assert_called_once_with(
        ["기존 Chunk"]
    )


def test_embedding_failure_preserves_database(environment):
    connection, _, lock, embedding = environment
    embedding.embed_documents.side_effect = RuntimeError(
        "Embedding service failed"
    )

    with pytest.raises(RuntimeError):
        service.reindex_pdf_document(**params())

    lock.assert_not_called()
    connection.execute.assert_not_called()


@pytest.mark.asyncio
async def test_technician_cannot_reindex(monkeypatch):
    authorize = AsyncMock()

    monkeypatch.setattr(
        documents, "authorize_document_access", authorize
    )

    with pytest.raises(HTTPException) as exc:
        await documents.reindex_document(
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
    authorize.assert_not_awaited()
