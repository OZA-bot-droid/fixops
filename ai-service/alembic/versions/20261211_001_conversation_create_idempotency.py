"""Support idempotent conversation creation."""

from alembic import op

revision = "20261211_001"
down_revision = "20261210_001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.drop_constraint(
        "ck_ai_message_requests_operation",
        "ai_message_requests",
        type_="check",
    )

    op.create_check_constraint(
        "ck_ai_message_requests_operation",
        "ai_message_requests",
        "operation IN ('START', 'MESSAGE', 'CREATE')",
    )


def downgrade() -> None:
    op.execute("""
        DO $$ BEGIN
            IF EXISTS (
                SELECT 1 FROM ai_message_requests
                WHERE operation = 'CREATE'
            ) THEN
                RAISE EXCEPTION
                    'Conversation creation receipts must be archived before downgrade';
            END IF;
        END $$
    """)

    op.drop_constraint(
        "ck_ai_message_requests_operation",
        "ai_message_requests",
        type_="check",
    )

    op.create_check_constraint(
        "ck_ai_message_requests_operation",
        "ai_message_requests",
        "operation IN ('START', 'MESSAGE')",
    )
