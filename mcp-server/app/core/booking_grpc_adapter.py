from datetime import date, datetime
import re
from typing import Any

from app.core.delegation import DelegatedContext


MAX_INT64 = 2**63 - 1

SCHEDULE_STATUSES = {
    "PENDING",
    "COUNTER_PROPOSED",
    "CONFIRMED",
    "REJECTED",
    "CANCELLED",
    "COMPLETED",
    "EXPIRED",
}


class BookingResponseError(RuntimeError):
    """잘못된 WorkOrder gRPC 응답."""


def positive_id(value: Any) -> bool:

    return (
        type(value) is int
        and 0 < value <= MAX_INT64
    )


def require(condition: bool) -> None:

    if not condition:
        raise ValueError("Invalid booking data")


def parse_instant(value: str) -> datetime:

    require(
        isinstance(value, str)
        and re.fullmatch(
            r"[0-9]{4}-[0-9]{2}-[0-9]{2}"
            r"T[0-9]{2}:[0-9]{2}:[0-9]{2}"
            r"(?:\.[0-9]{1,9})?(?:Z|\+00:00)",
            value,
        ) is not None
    )

    return datetime.fromisoformat(
        value.replace("Z", "+00:00")
    )


def optional(message, field: str):

    return (
        getattr(message, field)
        if message.HasField(field)
        else None
    )


def optional_name(message, field: str) -> str | None:
    value = optional(message, field)
    require(value is None or (isinstance(value, str) and len(value) <= 200))
    return value if value and value.strip() else None


def checked_at(response) -> str:

    parse_instant(response.checked_at)

    return response.checked_at


# 공통 예약 상세 데이터 변환
def schedule_item(item, context: DelegatedContext) -> dict:

    complex_id = optional(item, "complex_id")

    asset_id = optional(item, "asset_id")

    require(
        positive_id(item.schedule_id)
        and positive_id(item.work_order_id)
        and positive_id(item.organization_id)
        and positive_id(item.location_id)
        and item.organization_id == context.organization_id
        and complex_id == context.complex_id
        and (
            asset_id is None
            or positive_id(asset_id)
        )
    )

    require(
        item.status in SCHEDULE_STATUSES
        and bool(item.work_order_status.strip())
        and bool(item.work_order_title.strip())
    )

    require(
        parse_instant(item.end_at)
        > parse_instant(item.start_at)
    )

    parse_instant(item.created_at)

    parse_instant(item.updated_at)

    for field in (
        "confirmed_at",
        "cancelled_at",
        "completed_at",
    ):

        value = optional(item, field)

        if value is not None:
            parse_instant(value)

    return {
        "scheduleId": item.schedule_id,
        "workOrderId": item.work_order_id,
        "workOrderTitle": item.work_order_title,
        "technicianName": optional_name(item, "technician_name"),
        "requestedByName": optional_name(item, "requested_by_name"),
        "organizationId": item.organization_id,
        "complexId": complex_id,
        "locationId": item.location_id,
        "assetId": asset_id,
        "workOrderStatus": item.work_order_status,
        "startAt": item.start_at,
        "endAt": item.end_at,
        "status": item.status,
        "confirmedAt": optional(item, "confirmed_at"),
        "cancelledAt": optional(item, "cancelled_at"),
        "completedAt": optional(item, "completed_at"),
        "createdAt": item.created_at,
        "updatedAt": item.updated_at,
        "canCancel": item.can_cancel,
        "overdue": item.overdue,
        "delayRisk": item.delay_risk,
        "requestReason": optional(item, "request_reason"),
        "cancellationReason": optional(item, "cancellation_reason"),
    }


def ensure_unique_ids(items: list[dict]) -> None:

    ids = [item["scheduleId"] for item in items]

    require(len(ids) == len(set(ids)))


# 공통 페이지 응답 검증
def page_data(response, request, items: list[dict]) -> dict:

    require(
        response.page == request.page
        and response.size == request.size
        and response.size > 0
        and len(items) <= response.size
        and response.total_elements >= len(items)
        and response.total_pages
        == (
            response.total_elements
            + response.size
            - 1
        ) // response.size
    )

    ensure_unique_ids(items)

    return {
        "schedules": items,
        "page": response.page,
        "size": response.size,
        "totalElements": response.total_elements,
        "totalPages": response.total_pages,
        "checkedAt": checked_at(response),
    }


# 신고 기반 방문 예약 정보 변환
def report_booking_context(response, request) -> dict:

    require(
        positive_id(response.report_id)
        and response.report_id == request.report_id
        and bool(response.report_status.strip())
        and bool(response.booking_state.strip())
        and response.schedule_history_count >= 0
    )

    for field in (
        "work_order_id",
        "active_schedule_id",
        "display_schedule_id",
    ):

        value = optional(response, field)

        require(value is None or positive_id(value))

    duration = optional(
        response, "estimated_duration_minutes"
    )

    require(duration is None or duration > 0)

    display_start = optional(
        response, "display_schedule_start_at"
    )

    display_end = optional(
        response, "display_schedule_end_at"
    )

    if display_start is not None:
        parse_instant(display_start)

    if display_end is not None:
        parse_instant(display_end)

    if display_start is not None and display_end is not None:

        require(
            parse_instant(display_end)
            > parse_instant(display_start)
        )

    return {
        "reportId": response.report_id,
        "reportStatus": response.report_status,
        "workOrderId": optional(response, "work_order_id"),
        "workOrderTitle": optional(response, "work_order_title"),
        "workOrderStatus": optional(response, "work_order_status"),
        "estimatedDurationMinutes": duration,
        "technicianName": optional_name(response, "technician_name"),
        "bookingOwnerRole": optional(response, "booking_owner_role"),
        "hasActiveSchedule": response.has_active_schedule,
        "activeScheduleId": optional(response, "active_schedule_id"),
        "canRequestBooking": response.can_request_booking,
        "unavailableReason": optional(response, "unavailable_reason"),
        "bookingState": response.booking_state,
        "displayScheduleId": optional(response, "display_schedule_id"),
        "displayScheduleStatus": optional(response, "display_schedule_status"),
        "displayScheduleStartAt": display_start,
        "displayScheduleEndAt": display_end,
        "scheduleHistoryCount": response.schedule_history_count,
        "checkedAt": checked_at(response),
    }


# 신고별 예약 이력 항목 변환
def report_history_item(item) -> dict:

    require(
        positive_id(item.schedule_id)
        and item.status in SCHEDULE_STATUSES
        and parse_instant(item.end_at)
        > parse_instant(item.start_at)
    )

    return {
        "scheduleId": item.schedule_id,
        "status": item.status,
        "startAt": item.start_at,
        "endAt": item.end_at,
    }


# 월별 예약 제한일 응답 변환
def closed_days_data(response, request) -> dict:

    require(
        response.year == request.year
        and response.month == request.month
        and len(response.closed_days) <= 31
    )

    last_success_at = optional(
        response, "last_success_at"
    )

    if last_success_at is not None:
        parse_instant(last_success_at)

    if response.calendar_ready:
        require(last_success_at is not None)

    items = []
    seen_dates = set()

    for item in response.closed_days:

        day = date.fromisoformat(item.date)

        require(
            day.isoformat() == item.date
            and day.year == request.year
            and day.month == request.month
            and item.date not in seen_dates
            and item.reason in {"WEEKEND", "HOLIDAY"}
        )

        seen_dates.add(item.date)

        items.append({
            "date": item.date,
            "reason": item.reason,
            "name": optional(item, "name"),
        })

    return {
        "year": response.year,
        "month": response.month,
        "calendarReady": response.calendar_ready,
        "lastSuccessAt": last_success_at,
        "closedDays": items,
        "checkedAt": checked_at(response),
    }


# RPC별 응답 검증 및 변환
def adapt_booking_response(
    operation: str,
    response,
    request,
    context: DelegatedContext,
) -> dict:

    try:

        # 예약 목록 3종
        if operation in {
            "list_schedules",
            "list_my_schedules",
            "list_requested_schedules",
        }:

            items = [
                schedule_item(item, context)
                for item in response.schedules
            ]

            for item in items:

                if request.HasField("location_id"):
                    require(
                        item["locationId"] == request.location_id
                    )

                if request.HasField("asset_id"):
                    require(
                        item["assetId"] == request.asset_id
                    )

                if request.HasField("status"):
                    require(
                        item["status"] == request.status
                    )

                if request.HasField("from_at"):
                    require(
                        parse_instant(item["endAt"])
                        > parse_instant(request.from_at)
                    )

                if request.HasField("to_at"):
                    require(
                        parse_instant(item["startAt"])
                        < parse_instant(request.to_at)
                    )

            return page_data(
                response, request, items
            )

        # 예약 상세
        if operation == "get_schedule":

            require(response.HasField("schedule"))

            item = schedule_item(
                response.schedule, context
            )

            require(
                item["scheduleId"] == request.schedule_id
            )

            return {
                "schedule": item,
                "checkedAt": checked_at(response),
            }

        # 작업지시별 예약 이력
        if operation == "get_work_order_schedules":

            require(
                response.work_order_id
                == request.work_order_id
                and response.count == len(response.schedules)
                and response.count <= request.limit
                and (
                    not response.truncated
                    or response.count == request.limit
                )
            )

            items = [
                schedule_item(item, context)
                for item in response.schedules
            ]

            ensure_unique_ids(items)

            for item in items:
                require(
                    item["workOrderId"]
                    == request.work_order_id
                )

            return {
                "workOrderId": response.work_order_id,
                "schedules": items,
                "count": response.count,
                "truncated": response.truncated,
                "checkedAt": checked_at(response),
            }

        # 신고 기반 방문 예약 정보
        if operation == "get_report_booking_context":

            return report_booking_context(
                response, request
            )

        # 신고별 예약 이력
        if operation == "get_report_booking_history":

            require(
                response.report_id == request.report_id
            )

            items = [
                report_history_item(item)
                for item in response.schedules
            ]

            return {
                "reportId": response.report_id,
                **page_data(
                    response, request, items
                ),
            }

        # 제한 날짜
        if operation == "get_closed_days":

            return closed_days_data(
                response, request
            )

        # 예약 등록 및 취소
        if operation in {
            "create_schedule",
            "cancel_schedule",
        }:

            require(response.HasField("schedule"))

            item = schedule_item(
                response.schedule, context
            )

            if operation == "create_schedule":

                require(
                    item["workOrderId"]
                    == request.work_order_id
                    and parse_instant(item["startAt"])
                    == parse_instant(request.start_at)
                    and parse_instant(item["endAt"])
                    == parse_instant(request.end_at)
                )

                # 동일 요청 재시도에서는 최신 상태가 반환될 수 있으므로
                # 항상 CONFIRMED라고 강제하지 않는다.

            else:

                require(
                    item["scheduleId"] == request.schedule_id
                    and item["status"] == "CANCELLED"
                    and item["cancelledAt"] is not None
                    and item["canCancel"] is False
                )

            parse_instant(response.processed_at)

            return {
                "schedule": item,
                "processedAt": response.processed_at,
            }

        raise ValueError("Unsupported booking operation")

    except (
        ValueError,
        TypeError,
        AttributeError,
        OverflowError,
    ):

        raise BookingResponseError(
            "Invalid booking gRPC response"
        ) from None