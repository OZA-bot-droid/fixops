from sqlalchemy import (
    BigInteger,
    Boolean,
    CheckConstraint,
    ForeignKey,
    Index,
    Text,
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
