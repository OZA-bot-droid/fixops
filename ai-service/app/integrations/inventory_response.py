"""읽기 전용 Inventory MCP Tool의 응답 Contract를 정의하고 데이터 정합성을 검증"""
from datetime import datetime, timezone
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

# AI Agent에서 호출할 수 있는 Inventory Tool 허용 목록
ALLOWED_INVENTORY_TOOLS = frozenset({
    "get_part_stock", "get_low_stock_parts", "search_parts",
})


class ContractModel(BaseModel):
    """Inventory 응답 Model에 공통으로 적용할 데이터 검증 정책을 정의"""

    # 자동 타입 변환을 제한하고 Contract에 정의되지 않은 필드는 제외
    model_config = ConfigDict(strict=True, extra="ignore")


class InventoryMeta(ContractModel):
    """Inventory Tool 응답의 Source 및 조회 시각 정보를 정의하는 Model"""

    sourceService: Literal["inventory"]
    resourceId: str = Field(min_length=1, max_length=100)
    checkedAt: str = Field(min_length=1, max_length=40)
    visibility: Literal["organization"]


class Part(ContractModel):
    """부품 ID, SKU, 이름, 재고 수량 및 단위를 정의하는 공통 Model"""

    partId: int = Field(gt=0, le=2**63 - 1)
    quantity: int = Field(ge=0, le=2**63 - 1)
    sku: str = Field(max_length=200)
    name: str = Field(max_length=200)
    unit: str = Field(max_length=200)


class SearchPart(Part):
    """부품 검색 결과에 포함되는 활성 상태(ACTIVE)의 부품 Model"""

    status: Literal["ACTIVE"]


class LowStockPart(Part):
    """안전재고 미만 부품 조회 결과에 필요한 안전재고 정보를 포함하는 Model"""

    safetyStock: int = Field(ge=0, le=2**63 - 1)


class StockPart(LowStockPart):
    """특정 부품의 재고 상태 및 안전재고 미만 여부를 정의하는 Model"""

    status: Literal["ACTIVE", "INACTIVE"]
    belowSafetyStock: bool
    truncated: bool = False


class SearchPage(ContractModel):
    """부품 검색 결과 목록과 조회 개수 및 결과 제한 여부를 정의하는 Model"""

    items: list[SearchPart] = Field(max_length=50)
    count: int = Field(ge=0, le=50)
    truncated: bool


class LowStockPage(ContractModel):
    """안전재고 미만 부품 목록과 조회 개수 및 결과 제한 여부를 정의하는 Model"""

    items: list[LowStockPart] = Field(max_length=50)
    count: int = Field(ge=0, le=50)
    truncated: bool


def validate_inventory_response(
    name: str,
    arguments: dict,
    payload: dict
) -> dict:
    """Inventory Tool의 응답 Schema와 요청·응답 간 데이터 정합성을 검증"""

    # 실패 응답은 기존 공통 오류 응답을 유지
    if payload["ok"] is False:
        return payload

    # 요청한 Tool 이름과 응답의 Tool 이름 일치 여부 검증
    if payload.get("toolName") != name:
        raise ValueError("Mismatched inventory tool")

    # Source 정보 및 조회 시각 검증
    meta = InventoryMeta.model_validate(payload["data"])
    checked = datetime.fromisoformat(meta.checkedAt.replace("Z", "+00:00"))

    # Timezone 정보가 없는 조회 시각은 허용하지 않음
    if checked.utcoffset() is None:
        raise ValueError("Inventory timestamp requires timezone")

    # 조회 시각을 UTC 기준 ISO 8601 문자열로 정규화
    meta.checkedAt = checked.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")

    if name == "get_part_stock":

        # 특정 부품의 재고 응답 Schema 검증
        data = StockPart.model_validate(payload["data"])

        # 요청 부품 ID, Resource ID 및 안전재고 미만 여부 검증
        if (
            data.partId != arguments["partId"]
            or meta.resourceId != f"part:{data.partId}"
            or data.belowSafetyStock != (data.quantity < data.safetyStock)
        ):
            raise ValueError("Inconsistent stock response")

    elif name in ("search_parts", "get_low_stock_parts"):

        # 호출한 Tool에 맞는 목록 응답 Model 선택
        model = SearchPage if name == "search_parts" else LowStockPage
        data = model.model_validate(payload["data"])

        # Resource ID, 실제 조회 개수, 요청 limit 및 부품 ID 중복 여부 검증
        if (
            meta.resourceId != "part:list"
            or data.count != len(data.items)
            or data.count > arguments.get("limit", 10)
            or len({item.partId for item in data.items}) != data.count
        ):
            raise ValueError("Inconsistent inventory page")

        # 안전재고 미만 조회 결과가 실제 조건을 충족하는지 검증
        if name == "get_low_stock_parts" and any(
            item.quantity >= item.safetyStock
            for item in data.items
        ):
            raise ValueError("Invalid low-stock result")
    else:
        raise ValueError("Unknown inventory tool")

    # 검증된 업무 데이터와 Source 정보를 공통 MCP 응답 형식으로 반환
    return {
        "ok": True,
        "data": {
            **data.model_dump(),
            **meta.model_dump(),
        },
        "toolName": name,
        "traceId": payload["traceId"],
    }
