from pgvector.sqlalchemy import Vector

from app.db.models.rag_chunk import RagChunk


def test_rag_chunk_table_name():
    assert RagChunk.__tablename__ == "rag_chunks"


def test_rag_chunk_columns():
    columns = RagChunk.__table__.columns

    expected = {
        "id",
        "document_id",
        "organization_id",
        "complex_id",
        "filename",
        "page_number",
        "chunk_index",
        "content",
        "embedding",
    }

    assert set(columns.keys()) == expected


def test_rag_embedding_vector_type():
    column = RagChunk.__table__.columns["embedding"]

    assert isinstance(column.type, Vector)
    assert column.type.dim is None