from alembic.config import Config
from alembic.script import ScriptDirectory

from app.db.base import Base


def test_initial_revision_is_discoverable():
    cfg = Config("alembic.ini")
    directory = ScriptDirectory.from_config(cfg)
    revision = directory.get_revision("20261119_01")

    # heads = directory.get_heads()
    # assert heads == ["20261119_01"]
    # assert directory.get_revision(heads[0]).down_revision is None

    assert revision is not None
    assert revision.revision == "20261119_01"


# AI Service에 모델이 하나도 없는 초기 골격 상태를 검증하던 테스트
# def test_ai_models_are_not_invented_in_skeleton():
#     assert list(Base.metadata.tables) == []

# rag_chunks SQLAlchemy 모델을 추가했기 때문
# Base.metadata.tables는 SQLAlchemy의 Base에 등록된 테이블 목록을 가지고 있음
def test_rag_chunk_model_is_registered():
    assert "rag_chunks" in Base.metadata.tables

# 모델에 필요한 컬럼 검증
def test_rag_chunk_model_columns():
    table = Base.metadata.tables["rag_chunks"]

    assert "id" in table.columns
    assert "document_id" in table.columns
    assert "organization_id" in table.columns
    assert "complex_id" in table.columns
    assert "embedding" in table.columns
