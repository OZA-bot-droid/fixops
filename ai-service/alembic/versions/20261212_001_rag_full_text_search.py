"""Add GIN index for RAG full-text search."""

import sqlalchemy as sa
from alembic import op

revision = "20261212_001"
down_revision = "20261211_001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    """문서 Chunk의 단어 기반 검색을 위한 GIN 인덱스를 생성"""

    op.create_index(
        "ix_rag_chunks_content_fts",
        "rag_chunks",
        [
            sa.text("to_tsvector('simple', content)"),
        ],
        postgresql_using="gin",
    )


def downgrade() -> None:
    """문서 Chunk의 Full Text Search 인덱스를 제거"""

    op.drop_index(
        "ix_rag_chunks_content_fts",
        table_name="rag_chunks",
    )