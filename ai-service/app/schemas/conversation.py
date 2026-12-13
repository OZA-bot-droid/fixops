from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field, field_validator

from app.schemas.mcp_source import McpSource
from app.schemas.rag_source import RagSource


# 새로운 대화 생성 요청 데이터 model
# BaseModel : Pydantic이 제공하는 데이터 검증 부모 클래스
class ConversationCreate(BaseModel):
    # Field() : 필드에 기본값과 검증 조건 설정
    title: str = Field(
        # 입력값이 없을 때 사용할 기본값
        default="새 대화",
        # 문자열 최소, 최대 길이
        min_length=1,
        max_length=200,
    )
    # gt : Greater Than, 주어진 값보다 커야 한다는 조건
    complex_id: int | None = Field(
        default=None,
        gt=0,
    )

    @field_validator("title")
    @classmethod
    def validate_title(cls, value: str) -> str:
        """공백으로만 구성된 대화 제목을 거부."""
        if not value.strip():
            raise ValueError("Title must not be empty")

        return value


class ConversationResponse(BaseModel):
    id: UUID
    title: str
    complex_id: int | None
    created_at: datetime
    updated_at: datetime


class MessageCreate(BaseModel):
    message: str = Field(
        min_length=1,
        max_length=4000,
    )

    top_k: int = Field(
        default=3,
        ge=1,
        le=10,
    )

    @field_validator("message")
    @classmethod
    def validate_message(cls, value: str) -> str:
        """공백으로만 구성된 사용자 메시지를 거부."""
        if not value.strip():
            raise ValueError("Message must not be empty")

        return value


class MessageResponse(BaseModel):
    id: UUID
    conversation_id: UUID
    sequence_number: int = Field(gt=0)

    role: Literal["user", "assistant"]
    content: str
    sources: list[RagSource | McpSource] = Field(default_factory=list)
    created_at: datetime


class ConversationDetail(ConversationResponse):
    messages: list[MessageResponse]


class SendMessageResponse(BaseModel):
    user_message: MessageResponse
    assistant_message: MessageResponse

class ConversationStartRequest(MessageCreate):
    """새 대화의 첫 메시지 요청 클래스"""

    complex_id: int | None = Field(
        default=None,
        gt=0,
    )


class ConversationStartResponse(BaseModel):
    """새 대화 생성과 첫 AI 응답을 함께 반환 클래스"""

    conversation: ConversationResponse
    user_message: MessageResponse
    assistant_message: MessageResponse


class ConversationTitleUpdate(BaseModel):
    """채팅방 제목 수정 요청 클래스"""

    title: str = Field(
        min_length=1,
        max_length=200,
    )

    # Pydantic의 필드 검증 기능
    # 공백 제거
    @field_validator("title")
    @classmethod
    def validate_title(cls, value: str) -> str:
        title = value.strip()

        if not title:
            raise ValueError("Title must not be empty")

        return title
