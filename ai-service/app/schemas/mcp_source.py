"""MCP Tool의 업무 데이터 조회 결과에 대한 Source Schema를 정의"""

from typing import Literal

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    AwareDatetime,
    model_validator,
)


class McpSource(BaseModel):
    """MCP Tool의 조회 대상, 조회 시각 및 공개 범위를 정의"""

    # Schema에 정의되지 않은 추가 필드 입력 방지
    model_config = ConfigDict(extra="forbid")

    # Source 유형
    kind: Literal["mcp"]

    # 조회한 업무 데이터의 원본 Service
    source_service: Literal["inventory", "asset"]

    # 조회 대상 Resource ID
    # part:list 또는 part:양의 정수 형식만 허용
    resource_id: str = Field(pattern=r"^(part|asset):(list|[1-9][0-9]*)$", max_length=100)

    # Timezone 정보가 포함된 업무 데이터 조회 시각
    checked_at: AwareDatetime

    # 업무 데이터 조회에 사용한 MCP Tool 이름
    tool_name: Literal[
        "search_parts",
        "get_part_stock",
        "get_low_stock_parts",
        "get_asset_info",
        "search_assets",
    ]

    # 조회된 업무 데이터의 공개 범위
    visibility: Literal["organization", "complex"]

    # @model_validator : 여러 필드 사이의 관계를 검증
    @model_validator(mode="after")
    def validate_source(self) -> "McpSource":
        """필드 검증 이후 Service, Resource ID, Tool 및 공개 범위의 정합성을 검증"""

        # Inventory Source는 부품 관련 Tool과 조직 단위 공개 범위만 허용
        if self.source_service == "inventory":
            if (
                self.tool_name not in (
                    "search_parts",
                    "get_part_stock",
                    "get_low_stock_parts",
                )
                or not self.resource_id.startswith("part:")
                or self.visibility != "organization"
            ):
                raise ValueError("Invalid inventory source")

        # Asset Source는 설비 관련 Tool과 Resource ID만 허용
        elif self.source_service == "asset":
            if (
                self.tool_name not in (
                    "get_asset_info",
                    "search_assets",
                )
                or not self.resource_id.startswith("asset:")
            ):
                raise ValueError("Invalid asset source")

        # 목록 조회 Tool은 목록 Resource ID만 허용
        if self.tool_name in (
            "search_parts",
            "get_low_stock_parts",
            "search_assets",
        ):
            if not self.resource_id.endswith(":list"):
                raise ValueError("Invalid list resource")

        # 단건 조회 Tool은 개별 Resource ID만 허용
        elif self.resource_id.endswith(":list"):
            raise ValueError("Invalid detail resource")

        return self
