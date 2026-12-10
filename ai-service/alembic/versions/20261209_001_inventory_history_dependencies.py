"""Conservatively tag legacy personal AI answers and cached dependencies.

Revision ID: 20261209_001
Revises: 20261208_002
"""
from alembic import op

revision = "20261209_001"
down_revision = "20261208_002"
branch_labels = None
depends_on = None


def upgrade() -> None:
    # Historical MCP usage cannot reliably be reconstructed. Preserve all rows,
    # conservatively require PART_READ for pre-migration personal answers.
    op.execute("""
        UPDATE ai_messages m
        SET sources = (m.sources::jsonb || '[{"kind":"inventory_read"}]'::jsonb)::json
        FROM ai_conversations c
        WHERE m.conversation_id=c.id AND c.occupancy_version=0
          AND m.role='assistant' AND jsonb_typeof(m.sources::jsonb)='array'
          AND NOT m.sources::jsonb @> '[{"kind":"inventory_read"}]'::jsonb
    """)
    op.execute("""
        UPDATE ai_message_requests
        SET response_body=jsonb_set(response_body,'{assistant_message,sources}',
            (response_body #> '{assistant_message,sources}') || '[{"kind":"inventory_read"}]'::jsonb)
        WHERE occupancy_version=0 AND status='COMPLETED'
          AND jsonb_typeof(response_body #> '{assistant_message,sources}')='array'
          AND NOT (response_body #> '{assistant_message,sources}') @> '[{"kind":"inventory_read"}]'::jsonb
    """)
    # Derived summaries are rebuildable; tag rather than delete their contents.
    op.execute("""
        UPDATE ai_conversation_summaries s
        SET sources=s.sources || '[{"kind":"inventory_read"}]'::jsonb
        FROM ai_conversations c
        WHERE s.conversation_id=c.id AND c.occupancy_version=0
          AND jsonb_typeof(s.sources)='array'
          AND NOT s.sources @> '[{"kind":"inventory_read"}]'::jsonb
    """)


def downgrade() -> None:
    raise RuntimeError("Cannot safely distinguish legacy security markers from genuine inventory dependencies")
