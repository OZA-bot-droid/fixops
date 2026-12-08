"""Align conversation indexes and enforce message/request integrity."""
from alembic import op
import sqlalchemy as sa

revision = "20261205_003"
down_revision = "20261205_002"
branch_labels = None
depends_on = None


def upgrade():
    op.create_index("ix_ai_conversations_scope_order", "ai_conversations",
                    ["member_id", "organization_id", "complex_id",
                     sa.text("updated_at DESC"), sa.text("id DESC")])
    op.drop_index("ix_ai_conversations_owner", table_name="ai_conversations")
    op.drop_index("ix_ai_messages_conversation_created", table_name="ai_messages")
    op.create_check_constraint("ck_ai_messages_sources_array", "ai_messages",
                               "json_typeof(sources) = 'array'")
    op.create_check_constraint("ck_ai_message_requests_state", "ai_message_requests",
                               "(status = 'PROCESSING' AND owner_token IS NOT NULL AND lease_until IS NOT NULL AND response_body IS NULL) OR (status = 'COMPLETED' AND owner_token IS NULL AND lease_until IS NULL AND response_body IS NOT NULL AND jsonb_typeof(response_body) = 'object')")


def downgrade():
    op.drop_constraint("ck_ai_message_requests_state", "ai_message_requests", type_="check")
    op.drop_constraint("ck_ai_messages_sources_array", "ai_messages", type_="check")
    op.create_index("ix_ai_messages_conversation_created", "ai_messages",
                    ["conversation_id", "created_at"])
    op.create_index("ix_ai_conversations_owner", "ai_conversations",
                    ["member_id", "organization_id", "updated_at"])
    op.drop_index("ix_ai_conversations_scope_order", table_name="ai_conversations")
