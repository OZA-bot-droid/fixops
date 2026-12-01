from unittest.mock import MagicMock

import pytest

from app.rag.pgvector_store import PgVectorStore


def make_store(updated_rows=1):
    """가짜 DB 연결과 PgVectorStore를 구성한다."""

    connection = MagicMock()
    connection.execute.return_value.rowcount = updated_rows

    store = PgVectorStore(connection)

    return store, connection


def test_factory_document_deactivation():
    """FACTORY 문서는 complex_id=None으로 비활성화한다."""

    store, connection = make_store()

    result = store.deactivate_document(
        document_id=100,
        organization_id=1,
        complex_id=None,
    )

    assert result == 1

    # 첫 SQL은 문서 비활성화 UPDATE
    update_call = connection.execute.call_args_list[0]

    sql = update_call.args[0]
    params = update_call.args[1]

    assert "IS NOT DISTINCT FROM" in sql
    assert "is_active = FALSE" in sql

    assert params == (100, 1, None)

    # 두 번째 SQL은 해당 문서 Chunk 삭제
    assert connection.execute.call_count == 2

    delete_call = connection.execute.call_args_list[1]

    assert "DELETE FROM rag_chunks" in delete_call.args[0]
    assert delete_call.args[1] == (100, 1, None)


def test_missing_document_skips_chunk_deletion():
    """대상 문서가 없으면 Chunk 삭제를 실행하지 않는다."""

    store, connection = make_store(updated_rows=0)

    result = store.deactivate_document(
        document_id=999,
        organization_id=1,
        complex_id=20,
    )

    assert result == 0

    connection.execute.assert_called_once()


@pytest.mark.parametrize(
    "document_id,organization_id,complex_id",
    [
        (0, 1, None),
        (100, 0, None),
        (100, 1, -1),
        (100, 1, True),
        (True, 1, 20),
    ],
)
def test_invalid_document_scope(
    document_id,
    organization_id,
    complex_id,
):
    """유효하지 않은 범위는 SQL 실행 전에 차단한다."""

    store, connection = make_store()

    with pytest.raises(ValueError):
        store.deactivate_document(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
        )

    connection.execute.assert_not_called()
