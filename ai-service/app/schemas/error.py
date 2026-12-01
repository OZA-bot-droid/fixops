from datetime import datetime

from pydantic import BaseModel, Field


# 오류 코드와 메시지를 담는 model
class ErrorDetail(BaseModel):
    code: str
    message: str

# 전체 오류 응답 구조를 표현하는 모델
class ErrorResponse(BaseModel):
    success: bool = False
    error: ErrorDetail
    trace_id: str = Field(alias="traceId")
    timestamp: datetime
