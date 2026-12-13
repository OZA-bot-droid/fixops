"""AI Service 전용 Alembic Migration 실행 환경."""
from sqlalchemy import create_engine, pool

from alembic import context

from app.db.base import Base
from app.db.database_url import database_url

# Alembic이 참조할 SQLAlchemy 모델을 Metadata에 등록
from app.db.models.ai_conversation import AiConversation, AiMessage  # noqa: F401
from app.db.models.ai_conversation_summary import AiConversationSummary  # noqa: F401
from app.db.models.ai_message_request import AiMessageRequest  # noqa: F401
from app.db.models.rag_chunk import RagChunk  # noqa: F401
from app.db.models.rag_document import RagDocument, RagDocumentGrant  # noqa: F401



config = context.config

# noqa: F401 => 불필요한 import 경고 방지 => import의 부수 효과(Side Effect)가 필요
# 1.해당 module의 class 정의가 실행되고
# 2.SQLAlchemy가 rag_chunks 테이블 정보를 Base.metadata에 등록
# Alembic이 등록된 테이블 정보를 참조할 수 있게 됨

# metadata : Python 측에 정의된 스키마 정보
# Alembic이 별도로 실제 DB 스키마를 확인해 두 구조를 비교하는 것
# ... import Base, ... import RagChunk로 ORM 기반 class와 ORM model이 정의된 module을 가져옴
# 해당 import가 중요한 이유는 Python이 해당 모듈을 로드하면서 RagChunk 클래스 정의가 실행되고, 테이블 정보가 Base.metadata에 등록되기 때문

# ORM 모델과 실제 DB Schema 비교에 사용할 Metadata
target_metadata = Base.metadata

# Base.metadata : 등록된 table들의 구조 정보를 담는 객체
# Alembic은 이 정보를 참조해 실제 DB 스키마와 ORM 모델 사이의 차이를 분석할 수 있음

def run_migrations_offline() -> None:
    """DB에 직접 연결하지 않고 Migration SQL을 생성한다."""

    context.configure(
        url=database_url().render_as_string(hide_password=False),
        target_metadata=target_metadata,
        literal_binds=True,
        dialect_opts={"paramstyle": "named"},
        compare_type=True,
    )
    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    """PostgreSQL에 연결하여 Migration을 실행한다."""

    engine = create_engine(database_url(), poolclass=pool.NullPool)
    try:
        with engine.connect() as connection:
            context.configure(
                # 실제 PostgreSQL DB 연결
                connection=connection,
                # 개발자가 작성한 SQLAlchemy ORM 모델의 테이블 구조
                target_metadata=target_metadata,
                # 컬럼 자료형의 차이도 비교하도록 설정
                compare_type=True,
            )
            with context.begin_transaction():
                context.run_migrations()
    finally:
        engine.dispose()


if context.is_offline_mode():
    run_migrations_offline()
else:
    run_migrations_online()

# Alembic 명령어
# Python 환경에서 실행하는 CLI(Command Line Interface) 도구
# python, Alembic 설치 및 DB 환경변수 설정이 되어 있을 경우에 가능

# alembic upgrade head => 입력시 Alembic이 현재 데이터베이스의 Revision을 확인한 후, 필요한 Revision 파일에서 upgrade() 함수를 실행
# 1. 명령어 실행
# 2. 설정 읽기(alembic.ini, env.py를 load)
# 3. DB 연결(SQLAlchemy Engine으로 연결)
# 4. 현재 Revision 확인(alembic_version 확인)
# 5. 필요한 Revision 결정(현재 버전부터 head까지 경로 계산)
# 6. upgrade() 실행(현재 버전부터 head까지 경로 계산)
# 7. 버전 정보 갱신(성공적으로 적용된 Revision 기록)

# alembic downgrade -1 => Alembic이 현재 Revision에서 한 단계 이전으로 돌아가기 위해 해당 Revision의 downgrade() 함수를 실행
# Alembic이 현재 Revision을 확인
# 해당 Revision의 down_revision을 확인
# 현재 version의 downgrade()를 실행
# DB 스키마를 이전 상태로 변경
# 적용 Revision을 이전 version으로 갱신

# alembic revision --autogenerate -m "..."
# context.configure()로 Alembic에 DB 연결과 ORM 구조를 알려주고,
# --autogenerate로 두 구조의 차이를 비교해 마이그레이션 파일을 생성한 뒤,
# alembic upgrade head로 실제 DB에 적용

# alembic current
# DB에 적용된 버전을 확인 => 현재 Revision 출력

# alembic heads
# 코드상의 최신 Revision을 확인 => 최신 Revision 출력

# alembic history
# Revision 관계를 확인 => Revision 이력 출력
