"""Agent와 MCP Client에서 공통으로 사용할 Inventory Tool의 입력 Schema를 정의하고 검증"""
from pydantic import BaseModel, ConfigDict, Field


class InventoryArguments(BaseModel):
    """Inventory Tool의 엄격한 타입 검증 및 추가 필드 제한을 정의하는 공통 Model"""

    # 자동 타입 변환 및 정의되지 않은 필드 입력 방지
    model_config = ConfigDict(strict=True, extra="forbid")


class PartStockArguments(InventoryArguments):
    """특정 부품의 재고를 조회하기 위한 Tool 입력 Model."""
    partId: int = Field(ge=1, le=2**63 - 1)


class LowStockArguments(InventoryArguments):
    """안전재고 미만 부품 목록의 최대 조회 개수를 정의하는 Tool 입력 Model."""
    limit: int = Field(default=10, ge=1, le=50)


class SearchPartsArguments(LowStockArguments):
    """부품 검색 Keyword와 최대 조회 개수를 정의하는 Tool 입력 Model."""
    query: str | None = Field(default=None, min_length=1, max_length=100)


# Inventory Tool 이름과 입력 Schema를 매핑
_ARGUMENT_MODELS = {
    "get_part_stock": PartStockArguments,
    "get_low_stock_parts": LowStockArguments,
    "search_parts": SearchPartsArguments,
}


def validate_inventory_arguments(name: str, arguments: dict) -> None:
    """허용된 Inventory Tool인지 확인하고 해당 Tool의 입력 Schema를 검증한다."""

    model = _ARGUMENT_MODELS.get(name)

    if model is None:
        raise ValueError("Inventory MCP tool not allowed")

    model.model_validate(arguments)
