"""Durable, single-use booking approval requests."""
from alembic import op

revision = "20261214_002"
down_revision = "20261214_001"
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE ai_booking_confirmations (
            id UUID PRIMARY KEY,
            member_id BIGINT NOT NULL CHECK (member_id > 0),
            organization_id BIGINT NOT NULL CHECK (organization_id > 0),
            complex_id BIGINT CHECK (complex_id > 0),
            role VARCHAR(16) NOT NULL CHECK (role IN ('ADMIN', 'TECHNICIAN')),
            payload JSONB NOT NULL,
            expires_at TIMESTAMPTZ NOT NULL,
            state VARCHAR(16) NOT NULL DEFAULT 'PENDING'
                CHECK (state IN ('PENDING', 'CLAIMED', 'SUCCEEDED', 'FAILED', 'UNKNOWN')),
            created_at TIMESTAMPTZ NOT NULL DEFAULT now()
        )
    """)
    op.execute("CREATE INDEX ix_ai_booking_expiry ON ai_booking_confirmations(expires_at)")


def downgrade():
    op.drop_table("ai_booking_confirmations")
