from datetime import datetime

from sqlalchemy import (
    DateTime,
    BigInteger,
    Boolean,
    CheckConstraint,
    ForeignKey,
    Index,
    Text,
    Integer,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


class RagDocument(Base):
    __tablename__ = "rag_documents"

    id: Mapped[int] = mapped_column(
        BigInteger,
        primary_key=True,
    )

    organization_id: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
    )

    complex_id: Mapped[int | None] = mapped_column(
        BigInteger,
        nullable=True,
    )

    filename: Mapped[str] = mapped_column(
        Text,
        nullable=False,
    )

    visibility: Mapped[str] = mapped_column(
        Text,
        nullable=False,
        server_default="RESTRICTED",
    )

    is_active: Mapped[bool] = mapped_column(
        Boolean,
        nullable=False,
        server_default="true",
    )

    embedding_model: Mapped[str | None] = mapped_column(
        Text,
        nullable=True,
    )

    embedding_dimension: Mapped[int | None] = mapped_column(
        Integer,
        nullable=True,
    )

    content_hash: Mapped[str | None] = mapped_column(
        Text,
        nullable=True,
    )

    page_count: Mapped[int | None] = mapped_column(
        Integer,
        nullable=True,
    )

    text_page_count: Mapped[int | None] = mapped_column(
        Integer,
        nullable=True,
    )

    created_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )

    updated_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )

    deleted_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )

    indexed_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )

    __table_args__ = (
        CheckConstraint(
            "id > 0 AND organization_id > 0 "
            "AND (complex_id IS NULL OR complex_id > 0)",
            name="ck_rag_documents_scope",
        ),
        CheckConstraint(
            "visibility IN ('RESTRICTED', 'COMPLEX')",
            name="ck_rag_documents_visibility",
        ),
        Index(
            "ix_rag_documents_scope",
            "organization_id",
            "complex_id",
        ),
        CheckConstraint(
            "(embedding_model IS NULL "
            "AND embedding_dimension IS NULL) OR "
            "(embedding_model IS NOT NULL "
            "AND length(trim(embedding_model)) > 0 "
            "AND embedding_dimension IS NOT NULL "
            "AND embedding_dimension > 0)",
            name="ck_rag_documents_embedding_identity",
        ),
        CheckConstraint(
            "content_hash IS NULL OR "
            "content_hash ~ '^[0-9a-f]{64}$'",
            name="ck_rag_documents_content_hash",
        ),
        CheckConstraint(
            "(page_count IS NULL AND text_page_count IS NULL) OR "
            "(page_count IS NOT NULL AND text_page_count IS NOT NULL "
            "AND page_count > 0 "
            "AND text_page_count BETWEEN 1 AND page_count)",
            name="ck_rag_documents_page_counts",
        ),
        Index(
            "uq_rag_documents_active_content",
            "organization_id",
            text("COALESCE(complex_id, 0)"),
            "content_hash",
            unique=True,
            postgresql_where=text(
                "is_active AND content_hash IS NOT NULL"
            ),
        ),
    )


class RagDocumentGrant(Base):
    __tablename__ = "rag_document_grants"

    document_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey(
            "rag_documents.id",
            ondelete="CASCADE",
        ),
        primary_key=True,
    )

    member_id: Mapped[int] = mapped_column(
        BigInteger,
        primary_key=True,
    )

    __table_args__ = (
        CheckConstraint(
            "member_id > 0",
            name="ck_rag_document_grants_member",
        ),
        Index(
            "ix_rag_document_grants_member",
            "member_id",
        ),
    )
