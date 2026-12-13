"""방문 가능 시간 MCP 응답의 범위와 시간 정합성을 검증."""
from datetime import date, datetime, timedelta
from typing import Literal
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from pydantic import Field

from app.integrations.workorder_response import ContractModel, WorkOrderDetailMeta

ALLOWED_BOOKING_TOOLS = frozenset({"get_available_slots"})


class BookingMeta(WorkOrderDetailMeta):
    organizationId: int = Field(gt=0, le=2**63 - 1)
    complexId: int | None = Field(gt=0, le=2**63 - 1)
    operation: Literal["BOOKING_WRITE"]


class Slot(ContractModel):
    startAt: str = Field(max_length=40)
    endAt: str = Field(max_length=40)


class Availability(ContractModel):
    workOrderId: int = Field(gt=0, le=2**63 - 1)
    date: str = Field(pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    timeZone: str = Field(min_length=1, max_length=100)
    durationMinutes: int = Field(gt=0, le=1440)
    slotIntervalMinutes: int = Field(gt=0, le=1440)
    unavailableReason: str | None = Field(max_length=200)
    slots: list[Slot] = Field(max_length=1440)
    checkedAt: str = Field(max_length=64)


def _instant(value: str) -> datetime:
    parsed = datetime.fromisoformat(value)
    if parsed.utcoffset() != timedelta(0):
        raise ValueError("Booking timestamp must be UTC")
    return parsed


def validate_booking_response(
    name: str, arguments: dict, payload: dict, *,
    organization_id: int, complex_id: int | None,
) -> dict:
    if name not in ALLOWED_BOOKING_TOOLS or payload["toolName"] != name:
        raise ValueError("Mismatched Booking tool")
    if payload["ok"] is False:
        return payload

    meta = BookingMeta.model_validate(payload["meta"])
    data = Availability.model_validate(payload["data"])
    checked = _instant(data.checkedAt)
    if (data.workOrderId != arguments["workOrderId"]
            or data.date != arguments["date"]
            or meta.resourceId != str(data.workOrderId)
            or meta.organizationId != organization_id or meta.complexId != complex_id
            or meta.visibility != ("complex" if complex_id is not None else "organization")
            or checked != _instant(meta.checkedAt)
            or data.durationMinutes < data.slotIntervalMinutes
            or data.durationMinutes % data.slotIntervalMinutes
            or bool(data.slots) == bool((data.unavailableReason or "").strip())):
        raise ValueError("Inconsistent Booking response")

    try:
        zone = ZoneInfo(data.timeZone)
    except ZoneInfoNotFoundError as exc:
        raise ValueError("Invalid Booking timezone") from exc

    day = date.fromisoformat(data.date)
    duration = timedelta(minutes=data.durationMinutes)
    interval = timedelta(minutes=data.slotIntervalMinutes)
    previous = None
    for slot in data.slots:
        start, end = _instant(slot.startAt), _instant(slot.endAt)
        if (start <= checked or end - start != duration
                or start.astimezone(zone).date() != day
                or end.astimezone(zone).date() != day
                or (previous is not None and (start <= previous
                    or (start - previous) % interval != timedelta(0)))):
            raise ValueError("Inconsistent Booking slot")
        previous = start

    return {
        "ok": True, "toolName": name, "traceId": payload["traceId"],
        "data": {**data.model_dump(), **meta.model_dump(),
                 "resourceId": f"workorder:{data.workOrderId}"},
    }
