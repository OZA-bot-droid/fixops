"""add ai conversation history

Revision ID: 5fd9550db084
Revises: 356cb693c0ee
Create Date: 2026-11-25 17:16:50.852511
"""
from typing import Sequence, Union

import sqlalchemy as sa

from alembic import op

revision: str = '5fd9550db084'
down_revision: Union[str, None] = '356cb693c0ee'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table('ai_conversations',
    sa.Column('id', sa.UUID(), nullable=False),
    sa.Column('member_id', sa.BigInteger(), nullable=False),
    sa.Column('organization_id', sa.BigInteger(), nullable=False),
    sa.Column('complex_id', sa.BigInteger(), nullable=True),
    sa.Column('title', sa.String(length=200), nullable=False),
    sa.Column('created_at', sa.DateTime(timezone=True), nullable=False),
    sa.Column('updated_at', sa.DateTime(timezone=True), nullable=False),
    sa.CheckConstraint('complex_id IS NULL OR complex_id > 0', name='ck_ai_conversations_complex'),
    sa.CheckConstraint('member_id > 0 AND organization_id > 0', name='ck_ai_conversations_scope'),
    sa.PrimaryKeyConstraint('id')
    )
    op.create_index('ix_ai_conversations_owner', 'ai_conversations', ['member_id', 'organization_id', 'updated_at'], unique=False)

    op.create_table('ai_messages',
    sa.Column('id', sa.UUID(), nullable=False),
    sa.Column('conversation_id', sa.UUID(), nullable=False),
    sa.Column('role', sa.String(length=20), nullable=False),
    sa.Column('mode', sa.String(length=20), nullable=False),
    sa.Column('content', sa.Text(), nullable=False),
    sa.Column('sources', sa.JSON(), nullable=False),
    sa.Column('created_at', sa.DateTime(timezone=True), nullable=False),
    sa.CheckConstraint("mode IN ('CHAT', 'RAG')", name='ck_ai_messages_mode'),
    sa.CheckConstraint("role IN ('user', 'assistant')", name='ck_ai_messages_role'),
    sa.ForeignKeyConstraint(['conversation_id'], ['ai_conversations.id'], ondelete='CASCADE'),
    sa.PrimaryKeyConstraint('id')
    )
    op.create_index('ix_ai_messages_conversation_created', 'ai_messages', ['conversation_id', 'created_at'], unique=False)


def downgrade() -> None:
    op.drop_index('ix_ai_messages_conversation_created', table_name='ai_messages')
    op.drop_table('ai_messages')
    op.drop_index('ix_ai_conversations_owner', table_name='ai_conversations')
    op.drop_table('ai_conversations')
