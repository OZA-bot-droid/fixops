"""위임된 사용자 범위를 기반으로 예약 가능 시간을 조회하는 gRPC Client."""

import re
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from opentelemetry.trace import SpanKind

from app.core.telemetry import (
    operation_span,
    trace_metadata,
)
from app.core.delegation import DelegatedContext

from fixops.schedule.v1 import (
    schedule_pb2,
    schedule_pb2_grpc,
)

MAX_ID = 2**63 - 1


def _positive(value):
    return type(value) is int and 0 < value <= MAX_ID


def build_metadata(context: DelegatedContext, service_key: str):
    """Validate the transport contract without inferring identity from JWT claims."""
    if not isinstance(context, DelegatedContext):
        raise ValueError("Invalid delegated context")
    if (not isinstance(service_key, str) or service_key.startswith("REPLACE_")
            or len(service_key.encode("utf-8")) < 43
            or not re.fullmatch(r"[!-~]+", service_key)):
        raise ValueError("Invalid gRPC service credential")
    if (not isinstance(context.access_token, str)
            or not re.fullmatch(r"[A-Za-z0-9._~+/=-]+", context.access_token)):
        raise ValueError("Invalid delegated credential")
    if not _positive(context.organization_id) or (
            context.complex_id is not None and not _positive(context.complex_id)):
        raise ValueError("Invalid delegated scope")
    metadata = [
        ("x-fixops-service", "mcp"),
        ("x-fixops-service-key", service_key),
        ("authorization", "Bearer " + context.access_token),
        ("x-organization-id", str(context.organization_id)),
    ]
    if context.complex_id is not None:
        metadata.append(("x-complex-id", str(context.complex_id)))
    return tuple(metadata)


MAX_SLOTS = 1440


def _instant(value: str) -> datetime:
    if not isinstance(value, str) or not re.fullmatch(
            r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?(?:Z|\+00:00)", value):
        raise ValueError("Invalid schedule timestamp")
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def validate_response(response, work_order_id: int, target_date: str):
    if (not isinstance(response, schedule_pb2.AvailabilityResponse)
            or response.work_order_id != work_order_id or response.date != target_date):
        raise ValueError("Invalid schedule response scope")
    try:
        zone = ZoneInfo(response.time_zone)
        day = date.fromisoformat(target_date)
        checked = _instant(response.checked_at)
        duration = response.duration_minutes
        interval = response.slot_interval_minutes
        if not (0 < interval <= 1440 and interval <= duration <= 1440
                and duration % interval == 0):
            raise ValueError()
        if len(response.slots) > MAX_SLOTS or len(response.unavailable_reason) > 200:
            raise ValueError()
        if bool(response.slots) == bool(response.unavailable_reason.strip()):
            raise ValueError()
        ids, starts = set(), set()
        previous = None
        for slot in response.slots:
            start, end = _instant(slot.start_at), _instant(slot.end_at)
            if (not slot.slot_id.strip() or len(slot.slot_id) > 128 or slot.slot_id in ids
                    or start in starts or start <= checked
                    or start.astimezone(zone).date() != day or end.astimezone(zone).date() != day
                    or end - start != timedelta(minutes=duration)
                    or (previous is not None and (start <= previous or
                        (start - previous) % timedelta(minutes=interval) != timedelta(0)))):
                raise ValueError()
            ids.add(slot.slot_id)
            starts.add(start)
            previous = start
    except (ValueError, TypeError, OverflowError, ZoneInfoNotFoundError) as exc:
        raise ValueError("Invalid schedule response") from None
    return response


class ScheduleGrpcClient:

    def __init__(
        self,
        stub: schedule_pb2_grpc.ScheduleQueryServiceStub,
    ) -> None:
        self.stub = stub


    # 예약 가능 시간 조회
    async def get_available_slots(
        self,
        *,
        work_order_id: int,
        target_date: str,
        context: DelegatedContext,
        service_key: str,
    ) -> schedule_pb2.AvailabilityResponse:

        if not _positive(work_order_id):
            raise ValueError("work_order_id must be positive")

        if (
            not isinstance(target_date, str)
            or not re.fullmatch(
                r"[0-9]{4}-[0-9]{2}-[0-9]{2}",
                target_date,
            )
        ):
            raise ValueError("Invalid date format")

        try:
            date.fromisoformat(target_date)

        except ValueError as exc:
            raise ValueError("Invalid date format") from exc

        metadata = build_metadata(
            context,
            service_key,
        )

        request = schedule_pb2.AvailabilityRequest(
            work_order_id=work_order_id,
            date=target_date,
        )

        with operation_span(
            "schedule.get_available_slots",
            kind=SpanKind.CLIENT,
        ):
            outgoing = trace_metadata(metadata)

            response = await self.stub.GetAvailableSlots(
                request,
                timeout=2.0,
                metadata=outgoing,
            )

            return validate_response(
                response,
                work_order_id,
                target_date,
            )
