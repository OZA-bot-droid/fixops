"""Alembic Revision 및 RAG ORM 모델 구조 검증."""

from alembic.config import Config
from alembic.script import ScriptDirectory

from app.db.base import Base
from app.db.models.rag_chunk import RagChunk
from app.db.models.rag_document import RagDocument  # noqa: F401


def test_initial_revision_is_discoverable():
    """최초 Migration Revision을 조회할 수 있는지 검증한다."""

    cfg = Config("alembic.ini")
    directory = ScriptDirectory.from_config(cfg)

    revision = directory.get_revision("20261119_01")

    assert revision is not None
    assert revision.revision == "20261119_01"
    assert revision.down_revision is None


# AI Service에 모델이 하나도 없는 초기 골격 상태를 검증하던 테스트
# def test_ai_models_are_not_invented_in_skeleton():
#     assert list(Base.metadata.tables) == []

# rag_chunks SQLAlchemy 모델을 추가했기 때문
# Base.metadata.tables는 SQLAlchemy의 Base에 등록된 테이블 목록을 가지고 있음
def test_rag_chunk_model_is_registered():
    """RAG Chunk 모델이 SQLAlchemy Metadata에 등록되는지 검증한다."""

    assert Base.metadata.tables["rag_chunks"] is RagChunk.__table__

# 모델에 필요한 컬럼 검증
def test_rag_chunk_model_columns():
    """RAG Chunk 모델에 필요한 컬럼이 정의되어 있는지 검증한다."""

    table = RagChunk.__table__

    expected_columns = {
        "id",
        "document_id",
        "organization_id",
        "complex_id",
        "embedding",
    }

    assert expected_columns.issubset(table.columns.keys())
