"""add rag document acl

Revision ID: 356cb693c0ee
Revises: a535d0876793
Create Date: 2026-11-25 10:47:22.136347
"""
from typing import Sequence, Union

import sqlalchemy as sa

from alembic import op

revision: str = '356cb693c0ee'
down_revision: Union[str, None] = 'a535d0876793'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table('rag_documents',
    sa.Column('id', sa.BigInteger(), primary_key=True),
    sa.Column('organization_id', sa.BigInteger(), nullable=False),
    sa.Column('complex_id', sa.BigInteger(), nullable=False),
    sa.Column('filename', sa.Text(), nullable=False),
    sa.Column('visibility', sa.Text(), server_default='RESTRICTED', nullable=False),
    sa.Column('is_active', sa.Boolean(), server_default=sa.true(), nullable=False),
    sa.CheckConstraint("visibility IN ('RESTRICTED', 'COMPLEX')", name='ck_rag_documents_visibility'),
    sa.CheckConstraint('id > 0 AND organization_id > 0 AND complex_id > 0', name='ck_rag_documents_scope'),
    )
    op.create_index('ix_rag_documents_scope', 'rag_documents', ['organization_id', 'complex_id'], unique=False)
    op.create_table('rag_document_grants',
    sa.Column('document_id', sa.BigInteger()),
    sa.Column('member_id', sa.BigInteger()),
    sa.CheckConstraint('member_id > 0', name='ck_rag_document_grants_member'),
    sa.ForeignKeyConstraint(['document_id'], ['rag_documents.id'], ondelete='CASCADE'),
    sa.PrimaryKeyConstraint('document_id', 'member_id')
    )
    op.create_index('ix_rag_document_grants_member', 'rag_document_grants', ['member_id'], unique=False)


def downgrade() -> None:
    op.drop_index('ix_rag_document_grants_member', table_name='rag_document_grants')
    op.drop_table('rag_document_grants')
    op.drop_index('ix_rag_documents_scope', table_name='rag_documents')
    op.drop_table('rag_documents')
