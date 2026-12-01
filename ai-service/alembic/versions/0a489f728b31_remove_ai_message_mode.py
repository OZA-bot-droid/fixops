"""remove ai message mode

Revision ID: 0a489f728b31
Revises: 7c8f2b632d8f
Create Date: 2026-11-27 16:42:05.788773
"""
from typing import Sequence, Union

import sqlalchemy as sa

from alembic import op

revision: str = '0a489f728b31'
down_revision: Union[str, None] = '7c8f2b632d8f'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.drop_constraint("ck_ai_messages_mode", "ai_messages", type_="check")
    op.drop_column('ai_messages', 'mode')


def downgrade() -> None:
    op.add_column('ai_messages', sa.Column('mode', sa.VARCHAR(length=20), autoincrement=False, nullable=False))
    op.create_check_constraint("ck_ai_messages_mode", "ai_messages", "mode IN ('CHAT', 'RAG')")
