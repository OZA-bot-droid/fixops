"""Scope AI conversations and idempotency by occupancy period.

Revision ID: 20261208_001
Revises: 20261203_001
"""
import sqlalchemy as sa
from alembic import op

revision = "20261208_001"
down_revision = "20261203_001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    # Zero denotes personal accounts; positive values denote household occupancy.
    for table in ("ai_conversations", "ai_message_requests"):
        op.add_column(table, sa.Column("occupancy_version", sa.BigInteger(),
                                       nullable=False, server_default="0"))
        op.create_check_constraint(f"ck_{table}_occupancy", table,
                                   "occupancy_version >= 0")
    op.drop_constraint("pk_ai_message_requests", "ai_message_requests", type_="primary")
    op.create_primary_key("pk_ai_message_requests", "ai_message_requests",
                          ["member_id", "organization_id", "occupancy_version", "operation", "request_key"])
    op.create_index("ix_ai_conversations_occupancy_owner", "ai_conversations",
                    ["member_id", "organization_id", "occupancy_version", "updated_at"])


def downgrade() -> None:
    # Do not silently collapse distinct household scopes or discard records.
    op.execute("""DO $$ BEGIN
        IF EXISTS (SELECT 1 FROM ai_conversations WHERE occupancy_version > 0)
        OR EXISTS (SELECT 1 FROM ai_message_requests WHERE occupancy_version > 0)
        THEN RAISE EXCEPTION 'Household occupancy records must be archived before downgrade';
        END IF; END $$""")
    op.drop_index("ix_ai_conversations_occupancy_owner", table_name="ai_conversations")
    op.drop_constraint("pk_ai_message_requests", "ai_message_requests", type_="primary")
    op.create_primary_key("pk_ai_message_requests", "ai_message_requests",
                          ["member_id", "organization_id", "operation", "request_key"])
    for table in ("ai_message_requests", "ai_conversations"):
        op.drop_constraint(f"ck_{table}_occupancy", table, type_="check")
        op.drop_column(table, "occupancy_version")
