"""create rag chunks table

Revision ID: a535d0876793
Revises: 20261119_01
Create Date: 2026-11-22 20:47:58.405491
"""
from typing import Sequence, Union

import sqlalchemy as sa
from pgvector.sqlalchemy.vector import VECTOR

from alembic import op

revision: str = 'a535d0876793'
down_revision: Union[str, None] = '20261119_01'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    # op : Alembic에서 제공하는 데이터베이스 작업 객체
    # create_table : 실제 DB에 테이블을 생성하도록 하는 함수, 첫 번째 파라미터는 테이블 이름

    # sa.Column의 첫 번째 파라미터는 컬럼 이름
    # sa.BigInteger() : 큰 정수를 저장하는 자료형
    # nullable=False : Null 값을 허용하지 않음
    # sa.PrimaryKeyConstraint(컬럼명) : 해당 컬럼을 Primary Key 기본 키로 지정
    # VECTOR() : AI에서 생성한 숫자 백터를 저장하기 위한 컬럼

    op.create_table('rag_chunks',
                    sa.Column('id', sa.BigInteger(), autoincrement=True, nullable=False),
                    sa.Column('document_id', sa.BigInteger(), nullable=False),
                    sa.Column('organization_id', sa.BigInteger(), nullable=False),
                    sa.Column('complex_id', sa.BigInteger(), nullable=False),
                    sa.Column('filename', sa.Text(), nullable=False),
                    sa.Column('page_number', sa.Integer(), nullable=False),
                    sa.Column('chunk_index', sa.Integer(), nullable=False),
                    sa.Column('content', sa.Text(), nullable=False),
                    sa.Column('embedding', VECTOR(), nullable=False),
                    sa.CheckConstraint('chunk_index >= 0', name='ck_rag_chunk_index'),
                    sa.CheckConstraint('complex_id > 0', name='ck_rag_complex_positive'),
                    sa.CheckConstraint('document_id > 0', name='ck_rag_document_positive'),
                    sa.CheckConstraint('organization_id > 0', name='ck_rag_organization_positive'),
                    sa.CheckConstraint('page_number > 0', name='ck_rag_page_positive'),
                    sa.PrimaryKeyConstraint('id'),
                    sa.UniqueConstraint('document_id', 'page_number', 'chunk_index', name='uq_rag_document_page_chunk')
                    )
    op.create_index(op.f('ix_rag_chunks_complex_id'), 'rag_chunks', ['complex_id'], unique=False)
    op.create_index(op.f('ix_rag_chunks_organization_id'), 'rag_chunks', ['organization_id'], unique=False)

# op.create_index() : 인덱스 생성
# op.f() : 	Alembic 명명 규칙에서 이름이 이미 확정되었음을 표시, 이름이 바뀌지 않도록 함
# op.f(index명, 테이블명, 인덱스에 포함될 column, ...)
# unique : 중복값 허용

def downgrade() -> None:
    op.drop_index(op.f('ix_rag_chunks_organization_id'), table_name='rag_chunks')
    op.drop_index(op.f('ix_rag_chunks_complex_id'), table_name='rag_chunks')
    op.drop_table('rag_chunks')

# op.drop_index() : index 삭제
# op.drop_table() : table 삭제
