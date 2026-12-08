"""Remove unused document reindex lease."""

from alembic import op
import sqlalchemy as sa


revision = "20261208_001"
down_revision = "20261205_004"
branch_labels = None
depends_on = None


def upgrade():
    op.drop_constraint(
        "ck_rag_documents_reindex_lease",
        "rag_documents",
        type_="check",
    )

    op.drop_column(
        "rag_documents",
        "reindex_lease_until",
    )

    op.drop_column(
        "rag_documents",
        "reindex_owner",
    )


def downgrade():
    op.add_column(
        "rag_documents",
        sa.Column(
            "reindex_owner",
            sa.Uuid(),
            nullable=True,
        ),
    )

    op.add_column(
        "rag_documents",
        sa.Column(
            "reindex_lease_until",
            sa.DateTime(timezone=True),
            nullable=True,
        ),
    )

    op.create_check_constraint(
        "ck_rag_documents_reindex_lease",
        "rag_documents",
        "(reindex_owner IS NULL) = "
        "(reindex_lease_until IS NULL)",
    )