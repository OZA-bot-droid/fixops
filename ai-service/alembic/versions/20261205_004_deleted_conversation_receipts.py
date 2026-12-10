"""Remove cached conversation contents while preserving idempotency receipts."""
from alembic import op

revision = "20261205_004"
down_revision = "20261205_003"
branch_labels = None
depends_on = None


def upgrade():
    op.create_index("ix_ai_message_requests_conversation", "ai_message_requests", ["conversation_id"])

    # 대화방 삭제 이후에도 멱등성 기록을 유지하면서, 과거 AI 답변이 DB에 남거나 재전송되는 것을 방지하기 위한 데이터 정합성·보안 처리
    op.execute("""
        CREATE FUNCTION ai_redact_deleted_conversation_receipt()
        RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
            IF OLD.conversation_id IS NOT NULL AND NEW.conversation_id IS NULL THEN
                NEW.status := 'COMPLETED';
                NEW.owner_token := NULL;
                NEW.lease_until := NULL;
                NEW.response_body := '{"conversation_deleted": true}'::jsonb;
            END IF;
            RETURN NEW;
        END;
        $$
    """)
    op.execute("""
        CREATE TRIGGER trg_ai_redact_deleted_conversation_receipt
        BEFORE UPDATE OF conversation_id ON ai_message_requests
        FOR EACH ROW EXECUTE FUNCTION ai_redact_deleted_conversation_receipt()
    """)
    op.execute("""
        UPDATE ai_message_requests
        SET response_body = '{"conversation_deleted": true}'::jsonb
        WHERE conversation_id IS NULL AND status = 'COMPLETED'
    """)


def downgrade():
    op.execute("DROP TRIGGER trg_ai_redact_deleted_conversation_receipt ON ai_message_requests")
    op.execute("DROP FUNCTION ai_redact_deleted_conversation_receipt()")
    op.drop_index("ix_ai_message_requests_conversation", table_name="ai_message_requests")
    # Redacted conversation contents cannot be restored.
