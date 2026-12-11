from datetime import datetime
from uuid import UUID

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    PrimaryKeyConstraint,
    String,
    func,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.dialects.postgresql import UUID as PGUUID
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


class AiMessageRequest(Base):
    """AI 메시지 요청의 멱등성 상태를 관리한다."""

    __tablename__ = "ai_message_requests"

    member_id: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
    )

    organization_id: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
    )

    occupancy_version: Mapped[int] = mapped_column(
        BigInteger, nullable=False, server_default="0"
    )

    operation: Mapped[str] = mapped_column(
        String(20),
        nullable=False,
    )

    request_key: Mapped[UUID] = mapped_column(
        PGUUID(as_uuid=True),
        nullable=False,
    )

    payload_hash: Mapped[str] = mapped_column(
        String(64),
        nullable=False,
    )

    conversation_id: Mapped[UUID | None] = mapped_column(
        PGUUID(as_uuid=True),
        ForeignKey(
            "ai_conversations.id",
            ondelete="SET NULL",
        ),
        nullable=True,
    )

    status: Mapped[str] = mapped_column(
        String(20),
        nullable=False,
    )

    owner_token: Mapped[UUID | None] = mapped_column(
        PGUUID(as_uuid=True),
        nullable=True,
    )

    lease_until: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )

    response_body: Mapped[dict | None] = mapped_column(
        JSONB,
        nullable=True,
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        nullable=False,
    )

    __table_args__ = (
        Index("ix_ai_message_requests_conversation", "conversation_id"),
        CheckConstraint("(status = 'PROCESSING' AND owner_token IS NOT NULL AND lease_until IS NOT NULL AND response_body IS NULL) OR (status = 'COMPLETED' AND owner_token IS NULL AND lease_until IS NULL AND response_body IS NOT NULL AND jsonb_typeof(response_body) = 'object')", name="ck_ai_message_requests_state"),
        PrimaryKeyConstraint(
            "member_id",
            "organization_id",
            "occupancy_version",
            "operation",
            "request_key",
            name="pk_ai_message_requests",
        ),
        CheckConstraint("occupancy_version >= 0", name="ck_ai_message_requests_occupancy"),
        CheckConstraint(
            "status IN ('PROCESSING', 'COMPLETED')",
            name="ck_ai_message_requests_status",
        ),
        CheckConstraint(
            "operation IN ('START', 'MESSAGE', 'CREATE')",
            name="ck_ai_message_requests_operation",
        ),
    )
