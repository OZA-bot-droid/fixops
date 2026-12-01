from typing import Literal

# pydantic : 타입 힌트를 활용해 데이터의 구조와 값을 검증하는 라이브러리
# BaseModel : 데이터 검증 기능을 제공하는 부모 클래스
from pydantic import BaseModel, Field


class ChatTurn(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=4000)

# 입력 데이터를 표현하는 클래스
class ChatRequest(BaseModel):
    # 필드에 제약 조건을 부여하는 함수
    message: str = Field(min_length=1, max_length=4000)
    history: list[ChatTurn] = Field(
        default_factory=list,
        max_length=20,
    )
    # factory은 None
    complex_id: int | None = Field(default=None, gt=0)

# 응답의 데이터 구조를 정의하는 클래스
class ChatResponse(BaseModel):
    answer: str = Field()