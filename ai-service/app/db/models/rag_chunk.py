from pgvector.sqlalchemy import Vector
from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    ForeignKey,
    Index,
    Integer,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


# SQLAlchemy가 Python 클래스를 데이터베이스 테이블의 정의로 인식
# RAG(Retrieval-Augmented Generation) : 검색 증강 생성
# RAG는 일반적으로 문서를 저장하는 과정과 문서를 검색하는 과정을 구분
class RagChunk(Base):

    # 매핑할 DB 테이블 이름
    __tablename__ = "rag_chunks"

    # Mapped[...] : SQLAlchemy에서 ORM으로 매핑되는 속성임을 나타내는 타입 힌트
    # mapped_column() : 실제 DB 컬럼의 자료형과 추가 조건을 정의하는 함수
    # BigInteger : DB 컬럼의 자료형
    # primary_key=True : 기본 키로 지정
    # nullable=False : null 값 저장 금지
    # index=True : 해당 컬럼에 인덱스 생성 설정, 조회 성능 개선
    id: Mapped[int] = mapped_column(
        BigInteger,
        primary_key=True,
        autoincrement=True,
    )

    document_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("rag_documents.id", ondelete="CASCADE", name="fk_rag_chunks_document"),
        nullable=False,
    )

    organization_id: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
        index=True,
    )

    complex_id: Mapped[int | None] = mapped_column(
        BigInteger,
        nullable=True,
        index=True,
    )

    filename: Mapped[str] = mapped_column(
        Text,
        nullable=False,
    )

    # 원본 PDF의 어느 페이지에서 나왔는지 추적하기 위함
    page_number: Mapped[int] = mapped_column(
        Integer,
        nullable=False,
    )

    chunk_index: Mapped[int] = mapped_column(
        Integer,
        nullable=False,
    )

    content: Mapped[str] = mapped_column(
        Text,
        nullable=False,
    )

    # Embedding : 텍스트 등의 데이터를 숫자 벡터로 표현하는 기술
    # Vector : 숫자들이 순서대로 나열된 데이터
    # pgvector : PostgreSQL에서 벡터를 저장하고 유사도를 계산하도록 지원하는 확장 기능
    embedding: Mapped[list[float]] = mapped_column(
        Vector(),
        nullable=False,
    )

    __table_args__ = (
        # CheckConstraint : DB에 저장되는 값이 특정 조건을 만족하도록 제한하는 기능
        CheckConstraint(
            "document_id > 0",
            name="ck_rag_document_positive",
        ),
        CheckConstraint(
            "organization_id > 0",
            name="ck_rag_organization_positive",
        ),
        CheckConstraint(
            "complex_id IS NULL OR complex_id > 0",
            name="ck_rag_complex_positive",
        ),
        CheckConstraint(
            "page_number > 0",
            name="ck_rag_page_positive",
        ),
        CheckConstraint(
            "chunk_index >= 0",
            name="ck_rag_chunk_index",
        ),
        # UniqueConstraint : 주어진 모든 컬럼을 하나의 조합으로 묶어 중복을 금지,
        # 하나의 컬럼에서 중복된 값이 있어도 다른 컬럼이 중복되지 않은 값을 가지고 있으면 유효
        UniqueConstraint(
            "document_id",
            "page_number",
            "chunk_index",
            name="uq_rag_document_page_chunk",
        ),
        Index(
            "ix_rag_chunks_content_fts",
            text("to_tsvector('simple', content)"),
            postgresql_using="gin",
        ),
    )