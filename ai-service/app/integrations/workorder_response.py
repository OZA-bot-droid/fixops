"""WorkOrder MCP 조회 응답과 인증 범위의 정합성을 검증."""
from datetime import UTC, datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.integrations.workorder_arguments import Priority, Status

ALLOWED_WORKORDER_TOOLS = frozenset({
    "search_work_orders", "get_my_work_orders", "get_work_order",
})


class ContractModel(BaseModel):
    model_config = ConfigDict(strict=True, extra="ignore")


def normalize_timestamp(value: str) -> str:
    parsed = datetime.fromisoformat(value)
    if parsed.utcoffset() is None:
        raise ValueError("Timestamp requires timezone")
    return parsed.astimezone(UTC).isoformat().replace("+00:00", "Z")


class WorkOrderMeta(ContractModel):
    sourceService: Literal["workorder"]
    checkedAt: str = Field(max_length=64)
    visibility: Literal["organization", "complex"]

    @field_validator("checkedAt")
    @classmethod
    def validate_timestamp(cls, value: str) -> str:
        return normalize_timestamp(value)


class WorkOrderDetailMeta(WorkOrderMeta):
    resourceId: str = Field(pattern=r"^[1-9][0-9]{0,18}$")


class WorkOrderListMeta(WorkOrderMeta):
    resourceIds: list[str] = Field(max_length=50)


class WorkOrder(ContractModel):
    id: int = Field(gt=0, le=2**63 - 1)
    organizationId: int = Field(gt=0, le=2**63 - 1)
    complexId: int | None = Field(gt=0, le=2**63 - 1)
    locationId: int = Field(gt=0, le=2**63 - 1)
    assetId: int | None = Field(gt=0, le=2**63 - 1)
    title: str = Field(min_length=1, max_length=200)
    status: Status
    priority: Priority
    createdAt: str = Field(max_length=40)
    updatedAt: str = Field(max_length=40)
    reportedByName: str | None = Field(default=None, max_length=200)
    assignedToName: str | None = Field(default=None, max_length=200)
    locationName: str | None = Field(default=None, max_length=200)
    assetName: str | None = Field(default=None, max_length=200)

    @field_validator("createdAt", "updatedAt")
    @classmethod
    def validate_timestamp(cls, value: str) -> str:
        return normalize_timestamp(value)


class WorkOrderPage(ContractModel):
    items: list[WorkOrder] = Field(max_length=50)
    count: int = Field(ge=0, le=50)
    truncated: bool


def validate_workorder_response(
    name: str, arguments: dict, payload: dict, *,
    organization_id: int, complex_id: int | None,
) -> dict:
    if name not in ALLOWED_WORKORDER_TOOLS or payload["toolName"] != name:
        raise ValueError("Mismatched WorkOrder tool")
    if payload["ok"] is False:
        return payload

    if name == "get_work_order":
        meta = WorkOrderDetailMeta.model_validate(payload["meta"])
        data = WorkOrder.model_validate(payload["data"])
        rows = [data]
        if data.id != arguments["workOrderId"] or meta.resourceId != str(data.id):
            raise ValueError("Inconsistent WorkOrder detail")
        resource_id = f"workorder:{data.id}"
    else:
        meta = WorkOrderListMeta.model_validate(payload["meta"])
        data = WorkOrderPage.model_validate(payload["data"])
        rows = data.items
        ids = [row.id for row in rows]
        limit = arguments.get("limit", 10)
        if (data.count != len(rows) or data.count > limit
                or len(set(ids)) != len(ids)
                or meta.resourceIds != [str(i) for i in ids]
                or (data.truncated and data.count != limit)):
            raise ValueError("Inconsistent WorkOrder page")
        for row in rows:
            if any(arguments.get(k) is not None and getattr(row, k) != arguments[k]
                   for k in ("status", "priority", "assetId")):
                raise ValueError("Inconsistent WorkOrder filters")
        resource_id = "workorder:list"

    if meta.visibility != ("complex" if complex_id is not None else "organization"):
        raise ValueError("Inconsistent WorkOrder visibility")
    for row in rows:
        if (row.organizationId != organization_id or row.complexId != complex_id
                or not row.title.strip()):
            raise ValueError("Inconsistent WorkOrder scope")

    # 기존 Executor와 동일하게 검증된 Source 정보를 data 내부에 배치한다.
    return {
        "ok": True, "toolName": name, "traceId": payload["traceId"],
        "data": {**data.model_dump(), **meta.model_dump(), "resourceId": resource_id},
    }
