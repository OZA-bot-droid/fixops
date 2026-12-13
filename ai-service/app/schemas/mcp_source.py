"""MCP Tool의 업무 데이터 조회 결과에 대한 Source Schema를 정의"""

from typing import Annotated, Literal

from pydantic import (
    AwareDatetime,
    BaseModel,
    ConfigDict,
    Field,
    model_validator,
)


class McpSource(BaseModel):
    """MCP Tool의 조회 대상, 조회 시각 및 공개 범위를 정의"""

    # Schema에 정의되지 않은 추가 필드 입력 방지
    model_config = ConfigDict(extra="forbid")

    # Source 유형
    kind: Literal["mcp"]

    # 조회한 업무 데이터의 원본 Service
    source_service: Literal["inventory", "asset", "workorder"]

    # 조회 대상 Resource ID
    # 업무별 목록 또는 양의 정수 Resource ID
    resource_id: str = Field(pattern=r"^(part|asset|workorder):(list|[1-9][0-9]*)$", max_length=100)

    # WorkOrder 목록의 정확한 조회 대상. 기존 Source의 직렬화 형식은 유지.
    resource_ids: list[Annotated[int, Field(strict=True, gt=0, le=2**63 - 1)]] | None = Field(
        default=None, max_length=50, exclude_if=lambda value: value is None,
    )

    # Timezone 정보가 포함된 업무 데이터 조회 시각
    checked_at: AwareDatetime

    # 업무 데이터 조회에 사용한 MCP Tool 이름
    tool_name: Literal[
        "search_parts",
        "get_part_stock",
        "get_low_stock_parts",
        "get_asset_info",
        "search_assets",
        "search_work_orders",
        "get_my_work_orders",
        "get_work_order",
        "get_available_slots",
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

        elif self.source_service == "workorder":
            if (
                self.tool_name not in ("search_work_orders", "get_my_work_orders", "get_work_order", "get_available_slots")
                or not self.resource_id.startswith("workorder:")
            ):
                raise ValueError("Invalid WorkOrder source")

        if self.tool_name in ("search_work_orders", "get_my_work_orders"):
            if self.resource_ids is None or len(set(self.resource_ids)) != len(self.resource_ids):
                raise ValueError("Invalid WorkOrder list resources")
        elif self.resource_ids is not None:
            raise ValueError("Unexpected list resources")

        if self.source_service == "workorder" and not self.resource_id.endswith(":list"):
            if int(self.resource_id.split(":", 1)[1]) > 2**63 - 1:
                raise ValueError("Invalid WorkOrder resource ID")

        # 목록 조회 Tool은 목록 Resource ID만 허용
        if self.tool_name in (
            "search_parts",
            "get_low_stock_parts",
            "search_assets",
            "search_work_orders",
            "get_my_work_orders",
        ):
            if not self.resource_id.endswith(":list"):
                raise ValueError("Invalid list resource")

        # 단건 조회 Tool은 개별 Resource ID만 허용
        elif self.resource_id.endswith(":list"):
            raise ValueError("Invalid detail resource")

        return self
