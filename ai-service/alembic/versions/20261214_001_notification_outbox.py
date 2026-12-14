"""Durable AI indexing events. No historical backfill."""
from alembic import op
revision = "20261214_001"
down_revision = "20261212_001"
branch_labels = None
depends_on = None

def upgrade() -> None:
    op.execute("""
    CREATE TABLE ai_notification_outbox (
      event_id UUID PRIMARY KEY,
      document_id BIGINT NOT NULL CHECK(document_id>0),
      organization_id BIGINT NOT NULL CHECK(organization_id>0),
      complex_id BIGINT CHECK(complex_id>0),
      requester_member_id BIGINT NOT NULL CHECK(requester_member_id>0),
      occurred_at TIMESTAMPTZ NOT NULL,
      published_at TIMESTAMPTZ,
      publish_claim UUID,
      publish_error VARCHAR(40),
      attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
      next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      UNIQUE(document_id)
    );
    CREATE INDEX ix_ai_notification_pending ON ai_notification_outbox(next_attempt_at,occurred_at,event_id) WHERE published_at IS NULL;
    """)

def downgrade() -> None:
    op.drop_table("ai_notification_outbox")
