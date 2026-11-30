"""Initial empty revision: ai_db and vector extension are bootstrapped by Postgres.

Revision ID: 20261119_01
Revises:
"""
from typing import Sequence, Union

# revision : 현재 migration을 식별하는 고유 ID
# down_revision : 현재 Revision 바로 이전에 있는 Revision을 지정하는 값, None은 Revision 없음을 의미
revision: str = "20261119_01"
down_revision: Union[str, None] = None
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


# upgrade : 데이터베이스 스키마를 새로운 버전으로 변경하는 함수
def upgrade() -> None:
    # No AI domain tables exist in the source project yet.
    pass


# downgrade : Schema를 이전 버전으로 되돌리는 함수
def downgrade() -> None:
    pass

# Alembic : SQLAlchemy와 함께 사용하는 데이터베이스 스키마 마이그레이션 도구
# Schema(스키마) : 데이터베이스의 구조를 말함. table, column, 자료형, 제약조건 등이 해당
# Migration(마이그레이션) : 데이터베이스의 구조를 한 버전에서 다른 버전으로 변경하는 작업

# 1. SQLAlchemy ORM model 작성
# 2. Alembic Revision 생성
# 3. Migration 검토
# 4. Alembic Upgrade 실행
# 5. version 기록