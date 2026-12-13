"""Booking 조회 Tool 입력 Schema 및 검증."""
from datetime import date

from pydantic import BaseModel, ConfigDict, Field, field_validator


class BookingAvailabilityArguments(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")

    workOrderId: int = Field(gt=0, le=2**63 - 1)
    date: str = Field(pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

    @field_validator("date")
    @classmethod
    def validate_date(cls, value: str) -> str:
        date.fromisoformat(value)
        return value


def validate_booking_arguments(name: str, arguments: dict) -> None:
    if name != "get_available_slots":
        raise ValueError("Booking MCP tool not allowed")
    BookingAvailabilityArguments.model_validate(arguments)
