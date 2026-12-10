"""WorkOrder REST API 응답 검증 스키마."""

from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field


# PositiveId	        Java Long 범위 내 양수 ID 검증
# strict=True	        문자열이나 boolean을 정수로 자동 변환하지 않음
# extra="ignore"	    Tool에 필요하지 않은 응답 필드는 제외
# WorkOrderItem	        작업지시 한 건에 대한 응답 검증
# WorkOrderPage	        Java 페이지 응답 검증
# complexId = None	    단지가 없는 공장 조직 지원
# MAX_PAGE_SIZE = 20	AI에 한 번에 전달하는 목록 크기 제한

MAX_INT64 = 2**63 - 1
MAX_PAGE_SIZE = 20


PositiveId = Annotated[
    int,
    Field(strict=True, ge=1, le=MAX_INT64),
]


class WorkOrderItem(BaseModel):
    """작업지시 목록에서 필요한 필드."""

    model_config = ConfigDict(extra="ignore")

    id: PositiveId

    organizationId: PositiveId

    complexId: PositiveId | None = None

    title: str = Field(
        min_length=1,
        max_length=200,
    )

    status: str = Field(
        min_length=1,
        max_length=50,
    )

    assignedTo: PositiveId | None = None

    estimatedDurationMinutes: Annotated[
        int,
        Field(strict=True, ge=1),
    ] | None = None


class WorkOrderPage(BaseModel):
    """Java Spring Data Page 응답."""

    model_config = ConfigDict(extra="ignore")

    content: list[WorkOrderItem] = Field(
        max_length=MAX_PAGE_SIZE,
    )

    number: int = Field(
        strict=True,
        ge=0,
    )

    size: int = Field(
        strict=True,
        ge=1,
        le=MAX_PAGE_SIZE,
    )

    totalElements: int = Field(
        strict=True,
        ge=0,
    )

    totalPages: int = Field(
        strict=True,
        ge=0,
    )