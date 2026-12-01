"""complex id nullable

Revision ID: 7c8f2b632d8f
Revises: 952f60ff6a5b
Create Date: 2026-11-27 14:47:42.009533
"""
from typing import Sequence, Union

import sqlalchemy as sa

from alembic import op

revision: str = '7c8f2b632d8f'
down_revision: Union[str, None] = '952f60ff6a5b'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    # 1. 기존 complex_id 제약 제거
    op.drop_constraint(
        "ck_rag_documents_scope",
        "rag_documents",
        type_="check",
    )

    op.drop_constraint(
        "ck_rag_complex_positive",
        "rag_chunks",
        type_="check",
    )

    # 2. complex_id NULL 허용
    op.alter_column('rag_chunks', 'complex_id',
               existing_type=sa.BIGINT(),
               nullable=True)
    op.alter_column('rag_documents', 'complex_id',
               existing_type=sa.BIGINT(),
               nullable=True)

    # 3. 새로운 데이터 검증 조건 적용
    op.create_check_constraint(
        "ck_rag_documents_scope",
        "rag_documents",
        "id > 0 AND organization_id > 0 "
        "AND (complex_id IS NULL OR complex_id > 0)",
    )

    op.create_check_constraint(
        "ck_rag_complex_positive",
        "rag_chunks",
        "complex_id IS NULL OR complex_id > 0",
    )


def downgrade() -> None:
    # 이전 상태로 되돌릴 때 NULL 데이터가 남아 있으면
    # NOT NULL 제약 복원이 실패하므로 명시적으로 차단한다.
    connection = op.get_bind()

    null_count = connection.execute(
        sa.text(
            "SELECT "
            "(SELECT COUNT(*) FROM rag_documents "
            " WHERE complex_id IS NULL) + "
            "(SELECT COUNT(*) FROM rag_chunks "
            " WHERE complex_id IS NULL)"
        )
    ).scalar_one()

    if null_count > 0:
        raise RuntimeError(
            "Cannot downgrade: RAG records contain NULL complex_id"
        )

    op.drop_constraint(
        "ck_rag_documents_scope",
        "rag_documents",
        type_="check",
    )

    op.drop_constraint(
        "ck_rag_complex_positive",
        "rag_chunks",
        type_="check",
    )

    op.alter_column('rag_documents', 'complex_id',
               existing_type=sa.BIGINT(),
               nullable=False)
    op.alter_column('rag_chunks', 'complex_id',
               existing_type=sa.BIGINT(),
               nullable=False)

    op.create_check_constraint(
        "ck_rag_documents_scope",
        "rag_documents",
        "id > 0 AND organization_id > 0 AND complex_id > 0",
    )

    op.create_check_constraint(
        "ck_rag_complex_positive",
        "rag_chunks",
        "complex_id > 0",
    )
