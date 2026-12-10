import uuid
from datetime import UTC, datetime

from sqlalchemy import (
    JSON,
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    String,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.dialects.postgresql import UUID
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


def utc_now() -> datetime:
    return datetime.now(UTC)


class AiConversation(Base):
    __tablename__ = "ai_conversations"

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        primary_key=True,
        default=uuid.uuid4,
    )

    member_id: Mapped[int] = mapped_column(
        BigInteger, nullable=False
    )
    organization_id: Mapped[int] = mapped_column(
        BigInteger, nullable=False
    )
    occupancy_version: Mapped[int] = mapped_column(
        BigInteger, nullable=False, server_default="0"
    )
    complex_id: Mapped[int | None] = mapped_column(
        BigInteger, nullable=True
    )

    title: Mapped[str] = mapped_column(
        String(200),
        nullable=False,
        default="새 대화",
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        default=utc_now,
        nullable=False,
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        default=utc_now,
        onupdate=utc_now,
        nullable=False,
    )

    # 이 대화방에서 다음 메시지에 할당할 번호
    next_message_seq: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
        # 신규 대화방의 번호를 1부터 시작
        server_default="1",
    )

    __table_args__ = (
        CheckConstraint(
            "member_id > 0 AND organization_id > 0",
            name="ck_ai_conversations_scope",
        ),
        CheckConstraint(
            "complex_id IS NULL OR complex_id > 0",
            name="ck_ai_conversations_complex",
        ),
        CheckConstraint("occupancy_version >= 0", name="ck_ai_conversations_occupancy"),
        Index("ix_ai_conversations_occupancy_owner", "member_id", "organization_id", "occupancy_version", "updated_at"),
        Index(
            "ix_ai_conversations_scope_order",
            "member_id",
            "organization_id",
            "complex_id",
            text("updated_at DESC"),
            text("id DESC"),
        ),
        CheckConstraint(
            "next_message_seq > 0",
            name="ck_ai_conversations_next_message_seq",
        ),
    )


class AiMessage(Base):
    __tablename__ = "ai_messages"

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        primary_key=True,
        default=uuid.uuid4,
    )

    conversation_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        ForeignKey(
            "ai_conversations.id",
            ondelete="CASCADE",
        ),
        nullable=False,
    )

    role: Mapped[str] = mapped_column(
        String(20), nullable=False
    )
    content: Mapped[str] = mapped_column(
        Text, nullable=False
    )
    sources: Mapped[list] = mapped_column(
        JSON,
        default=list,
        nullable=False,
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        default=utc_now,
        nullable=False,
    )

    sequence_number: Mapped[int] = mapped_column(
        BigInteger,
        nullable=False,
    )

    __table_args__ = (
        CheckConstraint(
            "role IN ('user', 'assistant')",
            name="ck_ai_messages_role",
        ),
        CheckConstraint("json_typeof(sources) = 'array'", name="ck_ai_messages_sources_array"),
        UniqueConstraint(
            "conversation_id",
            "sequence_number",
            name="uq_ai_messages_conversation_sequence",
        ),
        CheckConstraint(
            "sequence_number > 0",
            name="ck_ai_messages_sequence_positive",
        ),
    )
