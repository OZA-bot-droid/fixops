from datetime import date
import math

from opentelemetry.trace import SpanKind

from app.clients.schedule_grpc_client import (
    ScheduleGrpcClient,
    build_metadata,
)

from app.core.booking_grpc_adapter import (
    BookingResponseError,
    SCHEDULE_STATUSES,
    adapt_booking_response,
    positive_id,
    parse_instant,
    require,
)

from app.core.delegation import DelegatedContext

from app.core.telemetry import (
    operation_span,
    trace_metadata,
)

from fixops.schedule.v1 import schedule_pb2


MAX_PAGE_SIZE = 20
MAX_HISTORY_LIMIT = 100
MAX_INT32 = 2**31 - 1


# 허용된 조회 RPC만 지정
QUERY_RPCS = {
    "list_schedules": (
        "ListSchedules",
        "ScheduleSearchRequest",
        "SchedulePageResponse",
    ),
    "list_my_schedules": (
        "ListMySchedules",
        "ScheduleSearchRequest",
        "SchedulePageResponse",
    ),
    "list_requested_schedules": (
        "ListRequestedSchedules",
        "ScheduleSearchRequest",
        "SchedulePageResponse",
    ),
    "get_schedule": (
        "GetSchedule",
        "GetScheduleRequest",
        "ScheduleResponse",
    ),
    "get_work_order_schedules": (
        "GetWorkOrderSchedules",
        "WorkOrderSchedulesRequest",
        "WorkOrderSchedulesResponse",
    ),
    "get_report_booking_context": (
        "GetReportBookingContext",
        "ReportBookingContextRequest",
        "ReportBookingContextResponse",
    ),
    "get_report_booking_history": (
        "GetReportBookingHistory",
        "ReportBookingHistoryRequest",
        "ReportBookingHistoryResponse",
    ),
    "get_closed_days": (
        "GetClosedDays",
        "ClosedDaysRequest",
        "ClosedDaysResponse",
    ),
}


COMMAND_RPCS = {
    "create_schedule": (
        "CreateSchedule",
        "CreateScheduleRequest",
        "ScheduleCommandResponse",
    ),
    "cancel_schedule": (
        "CancelSchedule",
        "CancelScheduleRequest",
        "ScheduleCommandResponse",
    ),
}


def integer_range(value, minimum, maximum):

    return (
        type(value) is int
        and minimum <= value <= maximum
    )


def allowed_fields(
    values: dict,
    allowed: set[str],
) -> None:

    require(set(values).issubset(allowed))


def optional_id(
    values: dict,
    name: str,
) -> None:

    if name in values:

        require(positive_id(values[name]))


def validate_page(
    values: dict,
    default_size: int,
) -> None:

    page = values.setdefault("page", 0)

    size = values.setdefault("size", default_size)

    require(
        integer_range(page, 0, MAX_INT32)
        and integer_range(size, 1, MAX_PAGE_SIZE)
    )


def valid_reason(
    reason,
    *,
    required: bool,
) -> bool:

    if reason is None:
        return not required

    if not isinstance(reason, str):
        return False

    if len(reason.encode("utf-16-le")) // 2 > 1000:
        return False

    return bool(reason.strip()) if required else True


# 조회 요청 생성 및 입력값 검증
def build_query_request(
    operation: str,
    **arguments,
):

    require(operation in QUERY_RPCS)

    values = {
        key: value
        for key, value in arguments.items()
        if value is not None
    }

    if operation in {
        "list_schedules",
        "list_my_schedules",
        "list_requested_schedules",
    }:

        allowed = {
            "location_id",
            "asset_id",
            "status",
            "from_at",
            "to_at",
            "page",
            "size",
            "sort",
        }

        # 관리자 목록에서만 기술자 검색 허용
        if operation == "list_schedules":

            allowed.add("technician_id")

        allowed_fields(values, allowed)

        for field in (
            "location_id",
            "asset_id",
            "technician_id",
        ):

            optional_id(values, field)

        if "status" in values:

            require(
                isinstance(values["status"], str)
                and values["status"] in SCHEDULE_STATUSES
            )

        for field in ("from_at", "to_at"):

            if field in values:

                parse_instant(values[field])

        if "from_at" in values and "to_at" in values:

            require(
                parse_instant(values["from_at"])
                < parse_instant(values["to_at"])
            )

        validate_page(values, 10)

        sort_value = values.setdefault(
            "sort", "startAt,asc"
        )

        require(
            isinstance(sort_value, str)
            and sort_value in {
                "startAt,asc",
                "startAt,desc",
                "createdAt,asc",
                "createdAt,desc",
                "updatedAt,asc",
                "updatedAt,desc",
            }
        )

    elif operation == "get_schedule":

        allowed_fields(values, {"schedule_id"})

        require(
            positive_id(values.get("schedule_id"))
        )

    elif operation == "get_work_order_schedules":

        allowed_fields(
            values, {"work_order_id", "limit"}
        )

        require(
            positive_id(values.get("work_order_id"))
            and integer_range(
                values.setdefault("limit", 20),
                1,
                MAX_HISTORY_LIMIT,
            )
        )

    elif operation == "get_report_booking_context":

        allowed_fields(values, {"report_id"})

        require(
            positive_id(values.get("report_id"))
        )

    elif operation == "get_report_booking_history":

        allowed_fields(
            values, {"report_id", "page", "size"}
        )

        require(
            positive_id(values.get("report_id"))
        )

        validate_page(values, 5)

    elif operation == "get_closed_days":

        allowed_fields(
            values, {"year", "month", "location_id"}
        )

        require(
            integer_range(values.get("year"), 1, 9999)
            and integer_range(values.get("month"), 1, 12)
        )

        optional_id(values, "location_id")

        date(values["year"], values["month"], 1)

    request_type = getattr(
        schedule_pb2, QUERY_RPCS[operation][1]
    )

    return request_type(**values)


# 기존 예약 등록 및 취소 요청 생성
def build_command_request(
    operation: str,
    *,
    confirmation_token: str,
    idempotency_key: str,
    **arguments,
):

    require(operation in COMMAND_RPCS)

    # 증표는 실제 승인 서버에서 발급한 값이어야 한다.
    # 여기서는 생성하지 않고 형식 및 길이만 검증한다.
    require(
        isinstance(confirmation_token, str)
        and bool(confirmation_token.strip())
        and len(confirmation_token) <= 1024
    )

    require(
        isinstance(idempotency_key, str)
        and bool(idempotency_key.strip())
        and len(idempotency_key.encode("utf-16-le")) // 2 <= 200
    )

    values = {
        key: value
        for key, value in arguments.items()
        if value is not None
    }

    if operation == "create_schedule":

        allowed_fields(
            values,
            {
                "work_order_id",
                "start_at",
                "end_at",
                "reason",
            },
        )

        require(
            positive_id(values.get("work_order_id"))
            and valid_reason(
                values.get("reason"),
                required=False,
            )
        )

        start_at = parse_instant(
            values.get("start_at")
        )

        end_at = parse_instant(
            values.get("end_at")
        )

        require(end_at > start_at)

    else:

        allowed_fields(
            values,
            {"schedule_id", "reason"},
        )

        require(
            positive_id(values.get("schedule_id"))
            and valid_reason(
                values.get("reason"),
                required=True,
            )
        )

    values["confirmation_token"] = confirmation_token

    values["idempotency_key"] = idempotency_key

    request_type = getattr(
        schedule_pb2,
        COMMAND_RPCS[operation][1],
    )

    return request_type(**values)


class BookingGrpcClient(ScheduleGrpcClient):

    def __init__(
        self,
        query_stub,
        command_stub=None,
        *,
        timeout: float = 2.0,
    ):

        super().__init__(query_stub)

        if (
            isinstance(timeout, bool)
            or not isinstance(timeout, (int, float))
            or not math.isfinite(timeout)
            or timeout <= 0
        ):

            raise ValueError("Invalid gRPC timeout")

        self.command_stub = command_stub

        self.timeout = timeout


    async def _invoke(
        self,
        *,
        operation: str,
        request,
        context: DelegatedContext,
        service_key: str,
        command: bool,
    ) -> dict:

        registry = (
            COMMAND_RPCS if command else QUERY_RPCS
        )

        require(operation in registry)

        rpc_name, request_name, response_name = (
            registry[operation]
        )

        request_type = getattr(
            schedule_pb2, request_name
        )

        response_type = getattr(
            schedule_pb2, response_name
        )

        require(isinstance(request, request_type))

        stub = (
            self.command_stub
            if command
            else self.stub
        )

        if stub is None:

            raise BookingResponseError(
                "Missing booking RPC stub"
            )

        metadata = build_metadata(
            context, service_key
        )

        rpc = getattr(stub, rpc_name)

        # 개인정보, 확인 증표, 요청 본문을 Span에 기록하지 않는다.
        with operation_span(
            f"schedule.{operation}",
            kind=SpanKind.CLIENT,
        ):

            response = await rpc(
                request,
                timeout=self.timeout,
                metadata=trace_metadata(metadata),
            )

            if not isinstance(response, response_type):

                raise BookingResponseError(
                    "Unexpected booking response type"
                )

            return adapt_booking_response(
                operation,
                response,
                request,
                context,
            )


    # 확장된 조회 RPC 공통 실행
    async def query(
        self,
        operation: str,
        request,
        *,
        context: DelegatedContext,
        service_key: str,
    ) -> dict:

        return await self._invoke(
            operation=operation,
            request=request,
            context=context,
            service_key=service_key,
            command=False,
        )


    # 실제 승인이 검증된 변경 RPC 호출 전용
    async def command(
        self,
        operation: str,
        request,
        *,
        context: DelegatedContext,
        service_key: str,
    ) -> dict:

        return await self._invoke(
            operation=operation,
            request=request,
            context=context,
            service_key=service_key,
            command=True,
        )