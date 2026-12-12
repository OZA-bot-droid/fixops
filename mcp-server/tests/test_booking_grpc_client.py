"""확장된 Booking gRPC Client 및 응답 Adapter 테스트."""

from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest

from app.clients.booking_grpc_client import (
    BookingGrpcClient,
    QUERY_RPCS,
    COMMAND_RPCS,
    build_query_request,
    build_command_request,
)

from app.core.booking_grpc_adapter import (
    BookingResponseError,
    adapt_booking_response,
)

from app.core.delegation import DelegatedContext

from fixops.schedule.v1 import schedule_pb2 as pb


GRPC_KEY = "g" * 48

CONTEXT = DelegatedContext(
    access_token="test-token",
    organization_id=12,
    complex_id=34,
)

WORK_ORDER_ID = 26
SCHEDULE_ID = 32
REPORT_ID = 15

START_AT = "2026-12-14T05:00:00Z"
END_AT = "2026-12-14T06:00:00Z"

CHECKED_AT = "2026-12-12T01:00:00Z"
CANCELLED_AT = "2026-12-12T02:00:00Z"

REQUEST_KEY = "test-request-key"

CONFIRMATION_TOKEN = "test-confirmation-token"


# =====================================
# 테스트용 공통 예약 응답
# =====================================

def schedule_item(
    status="CONFIRMED",
    **changes,
):

    values = {
        "schedule_id": SCHEDULE_ID,
        "work_order_id": WORK_ORDER_ID,
        "work_order_title": "욕실 누수 수리",
        "technician_name": "담당 기술자",
        "requested_by_name": "예약 요청자",
        "organization_id": 12,
        "complex_id": 34,
        "location_id": 55,
        "asset_id": 7,
        "work_order_status": "ASSIGNED",
        "start_at": START_AT,
        "end_at": END_AT,
        "status": status,
        "confirmed_at": CHECKED_AT,
        "created_at": CHECKED_AT,
        "updated_at": CHECKED_AT,
        "can_cancel": True,
        "overdue": False,
        "delay_risk": False,
        "request_reason": "방문 요청",
    }

    if status == "CANCELLED":

        values.update({
            "cancelled_at": CANCELLED_AT,
            "updated_at": CANCELLED_AT,
            "cancellation_reason": "일정 변경",
            "can_cancel": False,
        })

    values.update(changes)

    return pb.ScheduleItem(**values)


def schedule_page(
    page=0,
    size=10,
):

    return pb.SchedulePageResponse(
        schedules=[schedule_item()],
        page=page,
        size=size,
        total_elements=1,
        total_pages=1,
        checked_at=CHECKED_AT,
    )


# =====================================
# 1. Protobuf RPC 계약 확인
# =====================================

def test_expanded_proto_contract():

    query_service = (
        pb.DESCRIPTOR.services_by_name[
            "ScheduleQueryService"
        ]
    )

    command_service = (
        pb.DESCRIPTOR.services_by_name[
            "ScheduleCommandService"
        ]
    )

    assert {
        method.name
        for method in query_service.methods
    } == {
        "GetAvailableSlots",
        "ListSchedules",
        "ListMySchedules",
        "ListRequestedSchedules",
        "GetSchedule",
        "GetWorkOrderSchedules",
        "GetReportBookingContext",
        "GetReportBookingHistory",
        "GetClosedDays",
    }

    assert {
        method.name
        for method in command_service.methods
    } == {
        "CreateSchedule",
        "CancelSchedule",
    }


# =====================================
# 2. 예약 목록 조회 RPC 3종
# =====================================

@pytest.mark.asyncio
@pytest.mark.parametrize(
    "operation",
    [
        "list_schedules",
        "list_my_schedules",
        "list_requested_schedules",
    ],
)
async def test_list_schedules(operation):

    response = schedule_page()

    rpc_name = QUERY_RPCS[operation][0]

    rpc = AsyncMock(return_value=response)

    stub = SimpleNamespace(
        **{rpc_name: rpc}
    )

    client = BookingGrpcClient(stub)

    request = build_query_request(
        operation,
        location_id=55,
        asset_id=7,
        status="CONFIRMED",
    )

    result = await client.query(
        operation,
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    assert result["page"] == 0
    assert result["size"] == 10
    assert result["totalElements"] == 1
    assert result["totalPages"] == 1

    assert len(result["schedules"]) == 1

    item = result["schedules"][0]

    assert item["scheduleId"] == SCHEDULE_ID
    assert item["workOrderId"] == WORK_ORDER_ID
    assert item["technicianName"] == "담당 기술자"
    assert item["requestedByName"] == "예약 요청자"
    assert item["organizationId"] == 12
    assert item["complexId"] == 34
    assert item["status"] == "CONFIRMED"

    rpc.assert_awaited_once()

    args = rpc.await_args.args
    kwargs = rpc.await_args.kwargs

    assert args[0].location_id == 55
    assert args[0].asset_id == 7
    assert args[0].status == "CONFIRMED"

    assert args[0].page == 0
    assert args[0].size == 10
    assert args[0].sort == "startAt,asc"

    assert kwargs["timeout"] == 2.0

    metadata = dict(kwargs["metadata"])

    assert metadata["authorization"] == "Bearer test-token"
    assert metadata["x-fixops-service"] == "mcp"
    assert metadata["x-fixops-service-key"] == GRPC_KEY

    assert metadata["x-organization-id"] == "12"
    assert metadata["x-complex-id"] == "34"


# =====================================
# 3. 관리자 기술자 검색 허용
# =====================================

def test_admin_can_filter_technician():

    request = build_query_request(
        "list_schedules",
        technician_id=66,
    )

    assert request.HasField("technician_id")
    assert request.technician_id == 66


# 기술자 및 요청자 목록에서는 기술자 ID 검색 금지
@pytest.mark.parametrize(
    "operation",
    [
        "list_my_schedules",
        "list_requested_schedules",
    ],
)
def test_personal_list_rejects_technician_filter(
    operation,
):

    with pytest.raises(ValueError):

        build_query_request(
            operation,
            technician_id=66,
        )


# =====================================
# 4. 방문 예약 상세 조회
# =====================================

@pytest.mark.asyncio
async def test_get_schedule():

    response = pb.ScheduleResponse(
        schedule=schedule_item(),
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetSchedule=AsyncMock(
            return_value=response
        ),
    )

    client = BookingGrpcClient(stub)

    request = build_query_request(
        "get_schedule",
        schedule_id=SCHEDULE_ID,
    )

    result = await client.query(
        "get_schedule",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    item = result["schedule"]

    assert item["scheduleId"] == SCHEDULE_ID
    assert item["workOrderId"] == WORK_ORDER_ID
    assert item["technicianName"] == "담당 기술자"
    assert item["requestedByName"] == "예약 요청자"
    assert item["workOrderTitle"] == "욕실 누수 수리"

    assert item["organizationId"] == 12
    assert item["complexId"] == 34

    assert item["canCancel"] is True

    assert item["requestReason"] == "방문 요청"

    assert item["cancelledAt"] is None
    assert item["completedAt"] is None

    assert result["checkedAt"] == CHECKED_AT


# =====================================
# 5. 개인 세대: 단지 ID 없이 조회
# =====================================

@pytest.mark.asyncio
async def test_get_schedule_without_complex():

    context = DelegatedContext(
        access_token="test-token",
        organization_id=12,
        complex_id=None,
    )

    item = schedule_item()

    item.ClearField("complex_id")

    response = pb.ScheduleResponse(
        schedule=item,
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetSchedule=AsyncMock(
            return_value=response
        ),
    )

    request = build_query_request(
        "get_schedule",
        schedule_id=SCHEDULE_ID,
    )

    result = await BookingGrpcClient(stub).query(
        "get_schedule",
        request,
        context=context,
        service_key=GRPC_KEY,
    )

    assert result["schedule"]["complexId"] is None

    metadata = dict(
        stub.GetSchedule.await_args.kwargs["metadata"]
    )

    assert "x-complex-id" not in metadata


# =====================================
# 6. 작업지시별 예약 이력 조회
# =====================================

@pytest.mark.asyncio
async def test_get_work_order_schedules():

    response = pb.WorkOrderSchedulesResponse(
        work_order_id=WORK_ORDER_ID,
        schedules=[schedule_item()],
        count=1,
        truncated=False,
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetWorkOrderSchedules=AsyncMock(
            return_value=response
        ),
    )

    request = build_query_request(
        "get_work_order_schedules",
        work_order_id=WORK_ORDER_ID,
    )

    result = await BookingGrpcClient(stub).query(
        "get_work_order_schedules",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    assert request.limit == 20

    assert result["workOrderId"] == WORK_ORDER_ID
    assert result["count"] == 1

    assert result["truncated"] is False

    assert (
        result["schedules"][0]["scheduleId"]
        == SCHEDULE_ID
    )


# 작업지시별 예약 이력 최대 조회 제한
def test_work_order_history_truncated():

    request = build_query_request(
        "get_work_order_schedules",
        work_order_id=WORK_ORDER_ID,
        limit=1,
    )

    response = pb.WorkOrderSchedulesResponse(
        work_order_id=WORK_ORDER_ID,
        schedules=[schedule_item()],
        count=1,
        truncated=True,
        checked_at=CHECKED_AT,
    )

    result = adapt_booking_response(
        "get_work_order_schedules",
        response,
        request,
        CONTEXT,
    )

    assert result["count"] == 1
    assert result["truncated"] is True


# =====================================
# 7. 신고 기반 방문 예약 정보 조회
# =====================================

@pytest.mark.asyncio
async def test_get_report_booking_context():

    response = pb.ReportBookingContextResponse(
        report_id=REPORT_ID,
        report_status="REPORTED",
        work_order_id=WORK_ORDER_ID,
        work_order_title="욕실 누수 수리",
        work_order_status="ASSIGNED",
        technician_name="담당 기술자",
        estimated_duration_minutes=60,
        booking_owner_role="USER",
        has_active_schedule=False,
        can_request_booking=True,
        booking_state="BOOKING_AVAILABLE",
        schedule_history_count=0,
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetReportBookingContext=AsyncMock(
            return_value=response
        ),
    )

    request = build_query_request(
        "get_report_booking_context",
        report_id=REPORT_ID,
    )

    result = await BookingGrpcClient(stub).query(
        "get_report_booking_context",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    assert result["reportId"] == REPORT_ID

    assert result["workOrderId"] == WORK_ORDER_ID

    assert result["estimatedDurationMinutes"] == 60

    assert result["bookingOwnerRole"] == "USER"
    assert result["technicianName"] == "담당 기술자"

    assert result["canRequestBooking"] is True

    assert result["hasActiveSchedule"] is False

    assert result["activeScheduleId"] is None


# 연결된 작업지시가 없는 신고
def test_report_context_without_work_order():

    request = build_query_request(
        "get_report_booking_context",
        report_id=REPORT_ID,
    )

    response = pb.ReportBookingContextResponse(
        report_id=REPORT_ID,
        report_status="REPORTED",
        has_active_schedule=False,
        can_request_booking=False,
        booking_state="WAITING_ASSIGNMENT",
        unavailable_reason="담당 기술자 배정 대기",
        schedule_history_count=0,
        checked_at=CHECKED_AT,
    )

    result = adapt_booking_response(
        "get_report_booking_context",
        response,
        request,
        CONTEXT,
    )

    assert result["workOrderId"] is None

    assert result["activeScheduleId"] is None

    assert result["canRequestBooking"] is False

    assert (
        result["bookingState"]
        == "WAITING_ASSIGNMENT"
    )


# =====================================
# 8. 신고별 방문 예약 이력 조회
# =====================================

@pytest.mark.asyncio
async def test_get_report_booking_history():

    response = pb.ReportBookingHistoryResponse(
        report_id=REPORT_ID,
        schedules=[
            pb.ReportBookingHistoryItem(
                schedule_id=SCHEDULE_ID,
                status="CONFIRMED",
                start_at=START_AT,
                end_at=END_AT,
            )
        ],
        page=0,
        size=5,
        total_elements=1,
        total_pages=1,
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetReportBookingHistory=AsyncMock(
            return_value=response
        ),
    )

    request = build_query_request(
        "get_report_booking_history",
        report_id=REPORT_ID,
    )

    result = await BookingGrpcClient(stub).query(
        "get_report_booking_history",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    assert request.size == 5

    assert result["reportId"] == REPORT_ID
    assert result["totalElements"] == 1

    assert (
        result["schedules"][0]["scheduleId"]
        == SCHEDULE_ID
    )

    assert (
        result["schedules"][0]["status"]
        == "CONFIRMED"
    )


# =====================================
# 9. 방문 예약 제한 날짜 조회
# =====================================

@pytest.mark.asyncio
async def test_get_closed_days():

    response = pb.ClosedDaysResponse(
        year=2026,
        month=12,
        calendar_ready=True,
        last_success_at=CHECKED_AT,
        closed_days=[
            pb.ClosedDay(
                date="2026-12-12",
                reason="WEEKEND",
                name="토요일",
            ),
            pb.ClosedDay(
                date="2026-12-25",
                reason="HOLIDAY",
                name="기독탄신일",
            ),
        ],
        checked_at=CHECKED_AT,
    )

    stub = SimpleNamespace(
        GetClosedDays=AsyncMock(
            return_value=response
        ),
    )

    request = build_query_request(
        "get_closed_days",
        year=2026,
        month=12,
        location_id=55,
    )

    result = await BookingGrpcClient(stub).query(
        "get_closed_days",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    assert result["year"] == 2026
    assert result["month"] == 12

    assert result["calendarReady"] is True

    assert result["lastSuccessAt"] == CHECKED_AT

    assert len(result["closedDays"]) == 2

    assert (
        result["closedDays"][0]["reason"]
        == "WEEKEND"
    )

    assert (
        result["closedDays"][1]["name"]
        == "기독탄신일"
    )


def test_closed_days_without_calendar_data():

    request = build_query_request(
        "get_closed_days",
        year=2026,
        month=12,
    )

    response = pb.ClosedDaysResponse(
        year=2026,
        month=12,
        calendar_ready=False,
        checked_at=CHECKED_AT,
    )

    result = adapt_booking_response(
        "get_closed_days",
        response,
        request,
        CONTEXT,
    )

    assert result["calendarReady"] is False

    assert result["lastSuccessAt"] is None

    assert result["closedDays"] == []


# =====================================
# 10. 방문 예약 등록 RPC
# =====================================

@pytest.mark.asyncio
async def test_create_schedule():

    response = pb.ScheduleCommandResponse(
        schedule=schedule_item(),
        processed_at=CHECKED_AT,
    )

    command_stub = SimpleNamespace(
        CreateSchedule=AsyncMock(
            return_value=response
        ),
    )

    client = BookingGrpcClient(
        query_stub=None,
        command_stub=command_stub,
    )

    request = build_command_request(
        "create_schedule",
        confirmation_token=CONFIRMATION_TOKEN,
        idempotency_key=REQUEST_KEY,
        work_order_id=WORK_ORDER_ID,
        start_at=START_AT,
        end_at=END_AT,
        reason="방문 요청",
    )

    result = await client.command(
        "create_schedule",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    item = result["schedule"]

    assert item["scheduleId"] == SCHEDULE_ID
    assert item["workOrderId"] == WORK_ORDER_ID
    assert item["technicianName"] == "담당 기술자"
    assert item["requestedByName"] == "예약 요청자"
    assert item["status"] == "CONFIRMED"

    assert result["processedAt"] == CHECKED_AT

    command_stub.CreateSchedule.assert_awaited_once()

    sent_request = (
        command_stub.CreateSchedule.await_args.args[0]
    )

    assert (
        sent_request.confirmation_token
        == CONFIRMATION_TOKEN
    )

    assert (
        sent_request.idempotency_key
        == REQUEST_KEY
    )

    assert sent_request.work_order_id == WORK_ORDER_ID
    assert sent_request.start_at == START_AT
    assert sent_request.end_at == END_AT

    # 확인 증표 및 멱등성 키는 응답에 노출하지 않음
    assert CONFIRMATION_TOKEN not in str(result)
    assert REQUEST_KEY not in str(result)


# =====================================
# 11. 방문 예약 취소 RPC
# =====================================

@pytest.mark.asyncio
async def test_cancel_schedule():

    response = pb.ScheduleCommandResponse(
        schedule=schedule_item("CANCELLED"),
        processed_at=CANCELLED_AT,
    )

    command_stub = SimpleNamespace(
        CancelSchedule=AsyncMock(
            return_value=response
        ),
    )

    client = BookingGrpcClient(
        query_stub=None,
        command_stub=command_stub,
    )

    request = build_command_request(
        "cancel_schedule",
        confirmation_token=CONFIRMATION_TOKEN,
        idempotency_key=REQUEST_KEY,
        schedule_id=SCHEDULE_ID,
        reason="일정 변경",
    )

    result = await client.command(
        "cancel_schedule",
        request,
        context=CONTEXT,
        service_key=GRPC_KEY,
    )

    item = result["schedule"]

    assert item["scheduleId"] == SCHEDULE_ID

    assert item["status"] == "CANCELLED"

    assert item["cancelledAt"] == CANCELLED_AT

    assert item["cancellationReason"] == "일정 변경"

    assert item["canCancel"] is False

    command_stub.CancelSchedule.assert_awaited_once()

    sent_request = (
        command_stub.CancelSchedule.await_args.args[0]
    )

    assert (
        sent_request.confirmation_token
        == CONFIRMATION_TOKEN
    )

    assert (
        sent_request.idempotency_key
        == REQUEST_KEY
    )

    assert sent_request.schedule_id == SCHEDULE_ID

    assert CONFIRMATION_TOKEN not in str(result)


# =====================================
# 12. 잘못된 조회 요청 검증
# =====================================

@pytest.mark.parametrize(
    "operation, arguments",
    [
        ("get_schedule", {"schedule_id": 0}),
        ("get_schedule", {"schedule_id": True}),
        ("get_schedule", {"schedule_id": 2**63}),

        ("list_schedules", {"size": 0}),
        ("list_schedules", {"size": 21}),
        ("list_schedules", {"page": -1}),
        ("list_schedules", {"status": "INVALID"}),
        ("list_schedules", {"sort": "invalid,asc"}),
        ("list_schedules", {"organization_id": 999}),

        ("list_schedules", {
            "from_at": "2026-12-14T09:00:00"
        }),

        ("list_schedules", {
            "from_at": END_AT,
            "to_at": START_AT,
        }),

        ("get_work_order_schedules", {
            "work_order_id": WORK_ORDER_ID,
            "limit": 101,
        }),

        ("get_report_booking_context", {
            "report_id": -1,
        }),

        ("get_report_booking_history", {
            "report_id": REPORT_ID,
            "size": 21,
        }),

        ("get_closed_days", {
            "year": 2026,
            "month": 13,
        }),

        ("get_closed_days", {
            "year": 0,
            "month": 12,
        }),

        ("get_closed_days", {
            "year": 2026,
            "month": 12,
            "location_id": 0,
        }),
    ],
)
def test_invalid_query_request(
    operation,
    arguments,
):

    with pytest.raises(ValueError):

        build_query_request(
            operation,
            **arguments,
        )


# =====================================
# 13. 잘못된 변경 요청 검증
# =====================================

@pytest.mark.parametrize(
    "changes",
    [
        {"work_order_id": 0},

        {"confirmation_token": ""},

        {"confirmation_token": "x" * 1025},

        {"idempotency_key": ""},

        {"idempotency_key": "k" * 201},

        {"start_at": "invalid-date"},

        {"end_at": START_AT},

        {"reason": "x" * 1001},
    ],
)
def test_invalid_create_request(changes):

    arguments = {
        "confirmation_token": CONFIRMATION_TOKEN,
        "idempotency_key": REQUEST_KEY,
        "work_order_id": WORK_ORDER_ID,
        "start_at": START_AT,
        "end_at": END_AT,
        "reason": "방문 요청",
    }

    arguments.update(changes)

    with pytest.raises(ValueError):

        build_command_request(
            "create_schedule",
            **arguments,
        )


@pytest.mark.parametrize(
    "changes",
    [
        {"schedule_id": 0},
        {"reason": ""},
        {"reason": "   "},
        {"confirmation_token": ""},
        {"idempotency_key": ""},
    ],
)
def test_invalid_cancel_request(changes):

    arguments = {
        "confirmation_token": CONFIRMATION_TOKEN,
        "idempotency_key": REQUEST_KEY,
        "schedule_id": SCHEDULE_ID,
        "reason": "일정 변경",
    }

    arguments.update(changes)

    with pytest.raises(ValueError):

        build_command_request(
            "cancel_schedule",
            **arguments,
        )


# =====================================
# 14. 조회 응답 보안 검증
# =====================================

@pytest.mark.parametrize(
    "changes",
    [
        {"organization_id": 999},

        {"complex_id": 999},

        {"schedule_id": 999},

        {"schedule_id": 0},

        {"start_at": "invalid-time"},

        {"end_at": START_AT},

        {"status": "INVALID_STATUS"},
    ],
)
def test_reject_invalid_schedule_response(
    changes,
):

    request = build_query_request(
        "get_schedule",
        schedule_id=SCHEDULE_ID,
    )

    response = pb.ScheduleResponse(
        schedule=schedule_item(**changes),
        checked_at=CHECKED_AT,
    )

    with pytest.raises(BookingResponseError):

        adapt_booking_response(
            "get_schedule",
            response,
            request,
            CONTEXT,
        )


# 페이지 크기 및 총 페이지 수 불일치
@pytest.mark.parametrize(
    "changes",
    [
        {"page": 1},
        {"size": 5},
        {"total_elements": 0},
        {"total_pages": 2},
    ],
)
def test_reject_invalid_page_response(
    changes,
):

    request = build_query_request(
        "list_schedules",
    )

    response = schedule_page()

    for field, value in changes.items():

        setattr(
            response,
            field,
            value,
        )

    with pytest.raises(BookingResponseError):

        adapt_booking_response(
            "list_schedules",
            response,
            request,
            CONTEXT,
        )


def test_reject_duplicate_schedule_ids():

    request = build_query_request(
        "list_schedules",
    )

    response = pb.SchedulePageResponse(
        schedules=[
            schedule_item(),
            schedule_item(),
        ],
        page=0,
        size=10,
        total_elements=2,
        total_pages=1,
        checked_at=CHECKED_AT,
    )

    with pytest.raises(BookingResponseError):

        adapt_booking_response(
            "list_schedules",
            response,
            request,
            CONTEXT,
        )


# =====================================
# 15. 변경 응답 보안 검증
# =====================================

def test_reject_create_response_work_order_mismatch():

    request = build_command_request(
        "create_schedule",
        confirmation_token=CONFIRMATION_TOKEN,
        idempotency_key=REQUEST_KEY,
        work_order_id=WORK_ORDER_ID,
        start_at=START_AT,
        end_at=END_AT,
    )

    response = pb.ScheduleCommandResponse(
        schedule=schedule_item(
            work_order_id=999
        ),
        processed_at=CHECKED_AT,
    )

    with pytest.raises(BookingResponseError):

        adapt_booking_response(
            "create_schedule",
            response,
            request,
            CONTEXT,
        )


@pytest.mark.parametrize(
    "item",
    [
        schedule_item("CONFIRMED"),

        schedule_item(
            "CANCELLED",
            schedule_id=999,
        ),

        schedule_item(
            "CANCELLED",
            organization_id=999,
        ),

        schedule_item(
            "CANCELLED",
            can_cancel=True,
        ),
    ],
)
def test_reject_invalid_cancel_response(item):

    request = build_command_request(
        "cancel_schedule",
        confirmation_token=CONFIRMATION_TOKEN,
        idempotency_key=REQUEST_KEY,
        schedule_id=SCHEDULE_ID,
        reason="일정 변경",
    )

    response = pb.ScheduleCommandResponse(
        schedule=item,
        processed_at=CANCELLED_AT,
    )

    with pytest.raises(BookingResponseError):

        adapt_booking_response(
            "cancel_schedule",
            response,
            request,
            CONTEXT,
        )


# =====================================
# 16. 조회 및 변경 RPC 경계 분리
# =====================================

@pytest.mark.asyncio
async def test_query_cannot_call_command_rpc():

    request = build_command_request(
        "create_schedule",
        confirmation_token=CONFIRMATION_TOKEN,
        idempotency_key=REQUEST_KEY,
        work_order_id=WORK_ORDER_ID,
        start_at=START_AT,
        end_at=END_AT,
    )

    command_stub = SimpleNamespace(
        CreateSchedule=AsyncMock(),
    )

    client = BookingGrpcClient(
        query_stub=None,
        command_stub=command_stub,
    )

    with pytest.raises(ValueError):

        await client.query(
            "create_schedule",
            request,
            context=CONTEXT,
            service_key=GRPC_KEY,
        )

    command_stub.CreateSchedule.assert_not_awaited()


def test_rpc_registry_separation():

    assert len(QUERY_RPCS) == 8

    assert len(COMMAND_RPCS) == 2

    assert not (
        set(QUERY_RPCS)
        & set(COMMAND_RPCS)
    )

def test_schedule_member_names_optional():
    item = schedule_item()
    item.ClearField("technician_name")
    item.ClearField("requested_by_name")
    request = build_query_request("get_schedule", schedule_id=SCHEDULE_ID)
    result = adapt_booking_response("get_schedule", pb.ScheduleResponse(
        schedule=item, checked_at=CHECKED_AT), request, CONTEXT)
    assert result["schedule"]["technicianName"] is None
    assert result["schedule"]["requestedByName"] is None
