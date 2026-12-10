"""Enforce the RAG chunk parent document relationship. Add RAG embedding model identity."""
import sqlalchemy as sa
from alembic import op

revision = "20261204_001"
down_revision = "20261203_001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    # PostgreSQL validates existing rows; orphan chunks abort the migration.
    # Never delete or invent parent documents automatically.
    op.create_foreign_key(
        "fk_rag_chunks_document", "rag_chunks", "rag_documents",
        ["document_id"], ["id"], ondelete="CASCADE",
    )

    op.add_column(
        "rag_documents",
        sa.Column(
            "embedding_model",
            sa.Text(),
            nullable=True,
        ),
    )

    op.add_column(
        "rag_documents",
        sa.Column(
            "embedding_dimension",
            sa.Integer(),
            nullable=True,
        ),
    )

    op.create_check_constraint(
        "ck_rag_documents_embedding_identity",
        "rag_documents",
        """
        (
            embedding_model IS NULL
            AND embedding_dimension IS NULL
        )
        OR (
            embedding_model IS NOT NULL
            AND length(trim(embedding_model)) > 0
            AND embedding_dimension IS NOT NULL
            AND embedding_dimension > 0
        )
        """,
    )


def downgrade() -> None:
    op.drop_constraint("fk_rag_chunks_document", "rag_chunks", type_="foreignkey")
    op.drop_constraint(
        "ck_rag_documents_embedding_identity",
        "rag_documents",
        type_="check",
    )

    op.drop_column(
        "rag_documents",
        "embedding_dimension",
    )

    op.drop_column(
        "rag_documents",
        "embedding_model",
    )
