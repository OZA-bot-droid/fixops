from sqlalchemy.orm import DeclarativeBase


# DeclarativeBase : SQLAlchemy ORM 모델을 정의할 때 사용하는 기반 class
# ORM model은 해당 class를 상속받아 정의 가능
class Base(DeclarativeBase):
    """Registry for AI-owned SQLAlchemy tables only."""

# PostgreSQL : 관계형 데이터베이스 관리 시스템(RDBMS)

# SQLAlchemy : Python으로 SQL 및 ORM 작업을 수행하는 라이브러리 => python 코드로 DB 접근
# Psycopg : PostgreSQL 드라이버 => Python과 PostgreSQL 사이의 통신

# ORM(Object Relational Mapping) : 데이터베이스의 테이블과 Python 객체를 연결하는 기술