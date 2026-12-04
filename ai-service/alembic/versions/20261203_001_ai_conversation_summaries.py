"""Persist conversation summaries.

Revision ID: 20261203_001
Revises: 476eaadf1989
"""
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql
from alembic import op

revision = "20261203_001"
down_revision = "476eaadf1989"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "ai_conversation_summaries",
        sa.Column("conversation_id", sa.UUID(), sa.ForeignKey("ai_conversations.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("summary", sa.Text(), nullable=False),
        sa.Column("summarized_until_seq", sa.BigInteger(), nullable=False),
        sa.Column("sources", postgresql.JSONB(), nullable=False),
        sa.Column("version", sa.BigInteger(), nullable=False, server_default="1"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.Column("generation", sa.UUID, nullable=False, server_default=sa.text("gen_random_uuid()")),
        sa.CheckConstraint("summarized_until_seq > 0 AND version > 0", name="ck_ai_summary_progress"),
        sa.CheckConstraint("jsonb_typeof(sources) = 'array'", name="ck_ai_summary_sources"),
    )


def downgrade() -> None:
    op.drop_table("ai_conversation_summaries")
