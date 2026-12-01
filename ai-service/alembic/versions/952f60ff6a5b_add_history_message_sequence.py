"""add history message sequence

Revision ID: 952f60ff6a5b
Revises: 5fd9550db084
Create Date: 2026-11-26 17:25:06.006363
"""
from typing import Sequence, Union

import sqlalchemy as sa

from alembic import op

revision: str = '952f60ff6a5b'
down_revision: Union[str, None] = '5fd9550db084'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:

    # 1. 대화방의 다음 메시지 순서 컬럼
    op.add_column('ai_conversations', sa.Column('next_message_seq', sa.BigInteger(), server_default='1', nullable=False))

    # 2. 메시지 순서 컬럼
    op.add_column('ai_messages', sa.Column('sequence_number', sa.BigInteger(), nullable=False))

    # 3. 대화방 내 순서 번호 중복 방지
    op.create_unique_constraint('uq_ai_messages_conversation_sequence', 'ai_messages', ['conversation_id', 'sequence_number'])

    # 4. 다음 번호는 양수만 허용
    op.create_check_constraint(
        "ck_ai_conversations_next_message_seq",
        "ai_conversations",
        "next_message_seq > 0",
    )

    # 5. 메시지 순서 번호도 양수만 허용
    op.create_check_constraint(
        "ck_ai_messages_sequence_positive",
        "ai_messages",
        "sequence_number > 0",
    )


def downgrade() -> None:
    op.drop_constraint(
        "ck_ai_messages_sequence_positive",
        "ai_messages",
        type_="check",
    )

    op.drop_constraint(
        "ck_ai_conversations_next_message_seq",
        "ai_conversations",
        type_="check",
    )
    op.drop_constraint('uq_ai_messages_conversation_sequence', 'ai_messages', type_='unique')
    op.drop_column('ai_messages', 'sequence_number')
    op.drop_column('ai_conversations', 'next_message_seq')
