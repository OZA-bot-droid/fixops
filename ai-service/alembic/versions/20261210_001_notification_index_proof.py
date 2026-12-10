"""Reserve source evidence for future V4 indexing publisher."""
from alembic import op

revision = "20261210_001"
down_revision = "20261209_001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute("""
        CREATE TABLE notification_index_proofs (
            operation_id UUID PRIMARY KEY,
            document_id BIGINT NOT NULL REFERENCES rag_documents(id) ON DELETE CASCADE,
            requester_member_id BIGINT NOT NULL CHECK (requester_member_id > 0),
            indexed_at TIMESTAMPTZ NOT NULL DEFAULT now()
        )
    """)


def downgrade() -> None:
    op.drop_table("notification_index_proofs")
