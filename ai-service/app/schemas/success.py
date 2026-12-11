from datetime import UTC, datetime
from typing import Generic, Literal, TypeVar

from pydantic import BaseModel, Field


# TypeVar("T") : 데이터 타입을 가변적으로 지정
T = TypeVar("T")


# Generic[T] : 다양한 DTO를 동일한 응답 클래스에서 사용
class SuccessResponse(BaseModel, Generic[T]):
    # 성공 응답의 success 값은 반드시 True
    success: Literal[True] = True
    # 실제 반환할 업무 데이터
    data: T
    # default_factory : 응답 객체가 생성될 때마다 현재 시각 생성
    timestamp: datetime = Field(
        default_factory=lambda: datetime.now(UTC)
    )


def build_success_response(data: T) -> SuccessResponse[T]:
    return SuccessResponse(data=data)