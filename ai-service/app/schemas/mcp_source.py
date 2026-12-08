"""MCP Tool의 업무 데이터 조회 결과에 대한 Source Schema를 정의"""
from typing import Literal
from pydantic import BaseModel, ConfigDict, Field, AwareDatetime


class McpSource(BaseModel):
    """Inventory MCP Tool의 조회 대상, 조회 시각 및 공개 범위를 정의하는 Source Model"""

    # Schema에 정의되지 않은 추가 필드 입력 방지
    model_config = ConfigDict(extra="forbid")

    # Source 유형
    kind: Literal["mcp"]

    # 조회한 업무 데이터의 원본 Service
    source_service: Literal["inventory"]

    # 조회 대상 Resource ID
    # part:list 또는 part:양의 정수 형식만 허용
    resource_id: str = Field(pattern=r"^part:(list|[1-9][0-9]*)$", max_length=100)

    # Timezone 정보가 포함된 업무 데이터 조회 시각
    checked_at: AwareDatetime

    # 업무 데이터 조회에 사용한 MCP Tool 이름
    tool_name: Literal["search_parts", "get_part_stock", "get_low_stock_parts"]

    # 조회된 업무 데이터의 공개 범위
    visibility: Literal["organization"]
