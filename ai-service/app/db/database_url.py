"""AI database connection settings shared with Alembic and future repositories.

Use URL.create rather than manually interpolating passwords into a connection string.
"""

from sqlalchemy.engine import URL

from app.core.config import get_database_settings


def database_url() -> URL:
    settings = get_database_settings()

    # drivername : DB 종류와 driver 지정
    # username : DB 사용자 이름
    # password : DB 비밀번호
    # host : DB server 주소
    # port : DB server port
    # database : 접속할 테이터베이스 이름
    return URL.create(
        drivername="postgresql+psycopg",
        username=settings.db_user,
        password=settings.db_password,
        host=settings.db_host,
        port=settings.db_port,
        database=settings.db_name,
    )





# from sqlalchemy.orm import sessionmaker
# from sqlalchemy import create_engine

# Engine : 데이터베이스 연결을 관리하고 SQL을 실행할 수 있도록 하는 핵심 객체
# Engine은 DB Connection Pool을 관리
# pool_pre_ping : Connection Pool에서 연결을 가져올 때 연결이 유효한지 검사하는 파라미터, 오래되어 끊어진 DB 연결을 재사용하는 문제를 줄일 수 있음
# 항상 즉시 DB에 접속하는 것은 아님, SQLAlchemy는 보통 실제 연결이 필요해질 때 연결을 생성

# Session : ORM 객체를 조회하고 변경하며 Transaction을 관리하는 작업 단위
# sessionmaker() : Session 객체를 생성하는 팩토리를 구성하는 함수
# bind : Session이 사용할 Engine 지정
# autoflush=False : query 실행 전 자동 flush 동작 비활성화
# expire_on_commit=False : commit 후 ORM 객체 속성을 자동 만료하지 않음
