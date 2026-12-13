"""WorkOrder Tool 입력 Schema 및 검증."""
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

Status = Literal["REPORTED", "ASSIGNED", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED"]
Priority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]


class WorkOrderArguments(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")


class WorkOrderDetailArguments(WorkOrderArguments):
    workOrderId: int = Field(gt=0, le=2**63 - 1)


class WorkOrderSearchArguments(WorkOrderArguments):
    title: str = Field(default="", max_length=100)
    status: Status | None = None
    priority: Priority | None = None
    assetId: int | None = Field(default=None, gt=0, le=2**63 - 1)
    limit: int = Field(default=10, ge=1, le=50)


_ARGUMENT_MODELS = {
    "get_work_order": WorkOrderDetailArguments,
    "search_work_orders": WorkOrderSearchArguments,
    "get_my_work_orders": WorkOrderSearchArguments,
}


def validate_workorder_arguments(name: str, arguments: dict) -> None:
    model = _ARGUMENT_MODELS.get(name)
    if model is None:
        raise ValueError("WorkOrder MCP tool not allowed")
    model.model_validate(arguments)
