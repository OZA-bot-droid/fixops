from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class PartResponse(BaseModel):
    model_config = ConfigDict(strict=True, extra="ignore")

    id: int = Field(gt=0)
    sku: str
    name: str
    quantity: int = Field(ge=0)
    unit: str
    status: Literal["ACTIVE", "INACTIVE"]
    safetyStock: int | None = Field(default=None, ge=0)


class PartStockResponse(PartResponse):
    safetyStock: int = Field(ge=0)


class PartPageResponse(BaseModel):
    model_config = ConfigDict(strict=True, extra="ignore")

    content: list[PartResponse]
    page: int = Field(ge=0)
    size: int = Field(gt=0)
    totalElements: int = Field(ge=0)


class LowStockPageResponse(PartPageResponse):
    content: list[PartStockResponse]
