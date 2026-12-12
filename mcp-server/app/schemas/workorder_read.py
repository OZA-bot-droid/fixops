"""Strict, bounded REST query contracts (not booking contracts)."""
from datetime import datetime
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, AfterValidator

MAX_ID = 2**63 - 1
Id = Annotated[int, Field(strict=True, ge=1, le=MAX_ID)]
Page = Annotated[int, Field(strict=True, ge=0, le=2**31-1)]
Size = Annotated[int, Field(strict=True, ge=1, le=20)]
HistoryLimit = Annotated[int, Field(strict=True, ge=1, le=50)]
Status = Literal["REPORTED", "ASSIGNED", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED"]
Priority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]


class ReportFilters(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")
    locationId: Id | None = None
    title: str = Field(default="", max_length=200)
    status: Status | None = None
    page: Page = 0
    size: Size = 10

    def params(self):
        return {k: v for k, v in self.model_dump(exclude_none=True).items()
                if k != "title" or v.strip()} | ({"title": self.title.strip()} if self.title.strip() else {})


class WorkOrderFilters(ReportFilters):
    assetId: Id | None = None
    priority: Priority | None = None


class AdminWorkOrderFilters(WorkOrderFilters):
    assignedTo: Id | None = None


DisplayName = Annotated[str | None, Field(max_length=200),
                        AfterValidator(lambda value: value if value and value.strip() else None)]


class ResponseModel(BaseModel):
    # Explicit allowlist: unrelated fields, booking data and personal data never
    # pass through merely because a Java DTO gains a new property.
    model_config = ConfigDict(strict=True, extra="ignore")


class Record(ResponseModel):
    id: Id
    organizationId: Id
    complexId: Id | None
    locationId: Id
    title: str = Field(min_length=1, max_length=200)
    status: Status
    createdAt: str
    updatedAt: str

    @field_validator("title")
    @classmethod
    def nonblank(cls, value):
        if not value.strip():
            raise ValueError("Blank title")
        return value

    @field_validator("createdAt", "updatedAt")
    @classmethod
    def timestamps(cls, value):
        instant(value)
        return value


def instant(value: str) -> datetime:
    if len(value) > 40 or "T" not in value:
        raise ValueError("Invalid instant")
    result = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if result.tzinfo is None:
        raise ValueError("Missing timezone")
    return result


class ReportRecord(Record):
    reportedByName: DisplayName = None
    reviewedByName: DisplayName = None
    workOrderId: Id | None = None
    workOrderTitle: str | None = Field(default=None, max_length=200)


class WorkOrderRecord(Record):
    reportedByName: DisplayName = None
    assignedToName: DisplayName = None
    assetId: Id | None = None
    priority: Priority


class StatusHistory(ResponseModel):
    changedByName: DisplayName = None
    id: Id
    workOrderId: Id
    fromStatus: Status | None
    toStatus: Status
    createdAt: str

    @field_validator("createdAt")
    @classmethod
    def timestamp(cls, value):
        instant(value)
        return value


class AssignmentHistory(ResponseModel):
    fromTechnicianName: DisplayName = None
    toTechnicianName: DisplayName = None
    changedByName: DisplayName = None
    id: Id
    workOrderId: Id
    fromTechnicianId: Id | None
    toTechnicianId: Id | None
    createdAt: str

    @field_validator("createdAt")
    @classmethod
    def timestamp(cls, value):
        instant(value)
        return value


class PageEnvelope(ResponseModel):
    content: list[dict] = Field(max_length=20)
    number: Page
    size: Size
    totalElements: Annotated[int, Field(strict=True, ge=0, le=MAX_ID)]
    totalPages: Annotated[int, Field(strict=True, ge=0, le=2**31-1)]
