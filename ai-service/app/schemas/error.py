from datetime import datetime

from pydantic import BaseModel, Field



class ErrorDetail(BaseModel):
    """오류 코드와 메시지를 담는 model class"""
    code: str
    message: str


class ErrorResponse(BaseModel):
    """전체 오류 응답 구조를 표현하는 model class"""
    success: bool = False
    error: ErrorDetail
    trace_id: str = Field(alias="traceId")
    timestamp: datetime
