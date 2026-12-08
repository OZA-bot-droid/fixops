"""Add RAG document metadata and active PDF uniqueness."""

from alembic import op
import sqlalchemy as sa


revision = "20261205_002"
down_revision = "20261205_001"
branch_labels = None
depends_on = None


def upgrade():
    for name in (
        "created_at",
        "updated_at",
        "deleted_at",
        "indexed_at",
    ):
        op.add_column(
            "rag_documents",
            sa.Column(
                name,
                sa.DateTime(timezone=True),
                nullable=True,
            ),
        )

    op.add_column(
        "rag_documents",
        sa.Column("content_hash", sa.Text(), nullable=True),
    )

    for name in ("page_count", "text_page_count"):
        op.add_column(
            "rag_documents",
            sa.Column(name, sa.Integer(), nullable=True),
        )

    op.create_check_constraint(
        "ck_rag_documents_content_hash",
        "rag_documents",
        "content_hash IS NULL OR "
        "content_hash ~ '^[0-9a-f]{64}$'",
    )

    op.create_check_constraint(
        "ck_rag_documents_page_counts",
        "rag_documents",
        "(page_count IS NULL AND text_page_count IS NULL) OR "
        "(page_count IS NOT NULL AND text_page_count IS NOT NULL "
        "AND page_count > 0 "
        "AND text_page_count BETWEEN 1 AND page_count)",
    )

    op.create_index(
        "uq_rag_documents_active_content",
        "rag_documents",
        [
            "organization_id",
            sa.text("COALESCE(complex_id, 0)"),
            "content_hash",
        ],
        unique=True,
        postgresql_where=sa.text(
            "is_active AND content_hash IS NOT NULL"
        ),
    )


def downgrade():
    op.drop_index(
        "uq_rag_documents_active_content",
        table_name="rag_documents",
    )

    op.drop_constraint(
        "ck_rag_documents_page_counts",
        "rag_documents",
        type_="check",
    )

    op.drop_constraint(
        "ck_rag_documents_content_hash",
        "rag_documents",
        type_="check",
    )

    for name in (
        "content_hash",
        "page_count",
        "text_page_count",
        "created_at",
        "updated_at",
        "deleted_at",
        "indexed_at",
    ):
        op.drop_column("rag_documents", name)
