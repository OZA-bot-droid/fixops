"""Booking MCP Tool 및 gRPC Executor 통합 테스트."""

from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import grpc
import pytest
from pydantic import ValidationError

from app.services import booking_grpc_executor as executor
from app.tools import booking, booking_extended
from app.tools.booking_extended import (
    AdminScheduleFilters,
    PersonalScheduleFilters,
)
from fixops.schedule.v1 import (
    schedule_pb2 as pb,
)
from fixops.schedule.v1 import (
    schedule_pb2_grpc as pb_grpc,
)

MCP_KEY = "k" * 48

GRPC_KEY = "g" * 48

START_AT = "2026-12-14T05:00:00Z"

END_AT = "2026-12-14T06:00:00Z"

CHECKED_AT = "2026-12-12T01:00:00Z"

CANCELLED_AT = "2026-12-12T02:00:00Z"

CONFIRMATION_TOKEN = "test-confirmation-token"

REQUEST_KEY = "test-request-key"


# =====================================
# 테스트 환경 설정
# =====================================

@pytest.fixture
def settings(monkeypatch):

    settings = SimpleNamespace(
        mcp_service_key=MCP_KEY,

        workorder_grpc_enabled=True,

        booking_tools_enabled=True,

        workorder_grpc_target="127.0.0.1:9093",

        workorder_grpc_service_key=GRPC_KEY,

        workorder_grpc_timeout_seconds=2.0,
    )

    monkeypatch.setattr(
        executor,
        "get_settings",
        lambda: settings,
    )

    return settings


def make_headers(
    *,
    service_key=MCP_KEY,
    complex_id=34,
):

    headers = {
        "x-fixops-mcp-key": service_key,

        "authorization": "Bearer test-token",

        "x-organization-id": "12",
    }

    if complex_id is not None:

        headers["x-complex-id"] = str(complex_id)

    return headers


# =====================================
# 테스트용 MCP Tool 등록 객체
# =====================================

class FakeMCP:

    def __init__(self):

        self.tools = {}


    def tool(self):

        def register(function):

            self.tools[function.__name__] = function

            return function

        return register


# =====================================
# 1. 전체 Booking MCP Tool 등록
# =====================================

def test_register_booking_tools():

    mcp = FakeMCP()

    booking.register(mcp)

    assert set(mcp.tools) == {
        "get_available_slots",
        "list_schedules",
        "list_my_schedules",
        "list_requested_schedules",
        "get_schedule",
        "get_work_order_schedules",
        "get_report_booking_context",
        "get_report_booking_history",
        "get_closed_days",
    }

    # 변경 Tool은 아직 외부에 등록하지 않는다.
    assert "create_schedule" not in mcp.tools

    assert "cancel_schedule" not in mcp.tools

    assert "execute_approved_booking" not in mcp.tools


# =====================================
# 2. 관리자 검색 모델
# =====================================

def test_admin_schedule_filters():

    filters = AdminScheduleFilters(
        technicianId=66,
        locationId=55,
        status="CONFIRMED",
        page=0,
        size=10,
    )

    data = filters.model_dump(
        exclude_none=True
    )

    assert data["technician_id"] == 66

    assert data["location_id"] == 55

    assert data["status"] == "CONFIRMED"

    assert data["page"] == 0
    assert data["size"] == 10


# =====================================
# 3. 일반 검색 모델 보안 검증
# =====================================

@pytest.mark.parametrize(
    "arguments",
    [
        {"technicianId": 66},

        {"organizationId": 999},

        {"complexId": 999},

        {"locationId": 0},

        {"page": -1},

        {"size": 21},

        {"status": "INVALID"},

        {"confirmationToken": "fake-token"},
    ],
)
def test_personal_filters_validation(
    arguments,
):

    with pytest.raises(ValidationError):

        PersonalScheduleFilters(
            **arguments
        )


# =====================================
# 4. 모든 신규 Tool의 Executor 전달 검증
# =====================================

@pytest.mark.asyncio
@pytest.mark.parametrize(
    "tool_name, arguments, expected",
    [

        (
            "list_schedules",

            {
                "filters": AdminScheduleFilters(
                    technicianId=66
                )
            },

            {
                "technician_id": 66,
                "page": 0,
                "size": 10,
                "sort": "startAt,asc",
            },
        ),

        (
            "list_my_schedules",

            {
                "filters": PersonalScheduleFilters(
                    locationId=55
                )
            },

            {
                "location_id": 55,
                "page": 0,
                "size": 10,
                "sort": "startAt,asc",
            },
        ),

        (
            "list_requested_schedules",

            {},

            {
                "page": 0,
                "size": 10,
                "sort": "startAt,asc",
            },
        ),

        (
            "get_schedule",

            {"scheduleId": 32},

            {"schedule_id": 32},
        ),

        (
            "get_work_order_schedules",

            {"workOrderId": 26},

            {
                "work_order_id": 26,
                "limit": 20,
            },
        ),

        (
            "get_report_booking_context",

            {"reportId": 15},

            {"report_id": 15},
        ),

        (
            "get_report_booking_history",

            {"reportId": 15},

            {
                "report_id": 15,
                "page": 0,
                "size": 5,
            },
        ),

        (
            "get_closed_days",

            {
                "year": 2026,
                "month": 12,
                "locationId": 55,
            },

            {
                "year": 2026,
                "month": 12,
                "location_id": 55,
            },
        ),

    ],
)
async def test_extended_tool_delegation(
    tool_name,
    arguments,
    expected,
):

    mcp = FakeMCP()

    booking_extended.register_extended(mcp)

    context = SimpleNamespace(
        headers=make_headers()
    )

    executor_result = {
        "ok": True,
        "data": {},
    }

    with patch.object(
        booking_extended,
        "execute_booking_query",
        new_callable=AsyncMock,
        return_value=executor_result,
    ) as execute:

        result = await mcp.tools[tool_name](
            **arguments,
            ctx=context,
        )

    execute.assert_awaited_once_with(
        tool_name,
        headers=context.headers,
        **expected,
    )

    assert result == executor_result


# =====================================
# 5. 잘못된 MCP 인증 키 차단
# =====================================

@pytest.mark.asyncio
async def test_invalid_mcp_service_key(
    settings,
):

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_booking_query(
            "get_schedule",
            headers=make_headers(
                service_key="invalid"
            ),
            schedule_id=32,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "UNAUTHENTICATED"
    )

    assert result["error"]["retryable"] is False

    channel_factory.assert_not_called()


# =====================================
# 6. Booking 또는 gRPC 비활성화
# =====================================

@pytest.mark.asyncio
@pytest.mark.parametrize(
    "attribute",
    [
        "booking_tools_enabled",
        "workorder_grpc_enabled",
    ],
)
async def test_disabled_booking_tool(
    settings,
    attribute,
):

    setattr(
        settings,
        attribute,
        False,
    )

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_booking_query(
            "get_schedule",
            headers=make_headers(),
            schedule_id=32,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "DEPENDENCY_UNAVAILABLE"
    )

    channel_factory.assert_not_called()


# =====================================
# 7. 잘못된 요청값 차단
# =====================================

@pytest.mark.asyncio
async def test_invalid_request_never_opens_channel(
    settings,
):

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_booking_query(
            "get_schedule",
            headers=make_headers(),
            schedule_id=0,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "INVALID_INPUT"
    )

    channel_factory.assert_not_called()


# =====================================
# 8. 허용되지 않은 gRPC Target 차단
# =====================================

@pytest.mark.asyncio
async def test_invalid_grpc_target(
    settings,
):

    settings.workorder_grpc_target = (
        "invalid.example:9093"
    )

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_booking_query(
            "get_schedule",
            headers=make_headers(),
            schedule_id=32,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "DEPENDENCY_UNAVAILABLE"
    )

    channel_factory.assert_not_called()


# =====================================
# 9. 조회 Executor에서 변경 RPC 호출 금지
# =====================================

@pytest.mark.asyncio
async def test_query_rejects_command_operation(
    settings,
):

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_booking_query(
            "create_schedule",
            headers=make_headers(),
            work_order_id=26,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "INVALID_INPUT"
    )

    channel_factory.assert_not_called()


# =====================================
# 10. 사용자 확인 증표 없는 변경 차단
# =====================================

@pytest.mark.asyncio
async def test_missing_confirmation_token(
    settings,
):

    with patch.object(
        executor.grpc.aio,
        "insecure_channel",
    ) as channel_factory:

        result = await executor.execute_approved_booking(
            "create_schedule",
            headers=make_headers(),
            confirmation_token="",
            idempotency_key=REQUEST_KEY,
            work_order_id=26,
            start_at=START_AT,
            end_at=END_AT,
        )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "ORG_ACCESS_DENIED"
    )

    channel_factory.assert_not_called()


# =====================================
# 실제 gRPC 통신 테스트용 예약 데이터
# =====================================

def schedule_item(
    status="CONFIRMED",
):

    values = {
        "schedule_id": 32,
        "work_order_id": 26,
        "work_order_title": "욕실 누수 수리",
        "organization_id": 12,
        "complex_id": 34,
        "location_id": 55,
        "work_order_status": "ASSIGNED",
        "start_at": START_AT,
        "end_at": END_AT,
        "status": status,
        "created_at": CHECKED_AT,
        "updated_at": CHECKED_AT,
        "confirmed_at": CHECKED_AT,
        "can_cancel": True,
    }

    if status == "CANCELLED":

        values.update({
            "cancelled_at": CANCELLED_AT,
            "updated_at": CANCELLED_AT,
            "can_cancel": False,
            "cancellation_reason": "일정 변경",
        })

    return pb.ScheduleItem(
        **values
    )


# =====================================
# 테스트 전용 gRPC Query Server
# =====================================

class TestQueryServicer(
    pb_grpc.ScheduleQueryServiceServicer
):

    __test__ = False


    def __init__(self):

        self.metadata = None

        self.request = None


    async def ListSchedules(
        self,
        request,
        context,
    ):

        self.metadata = dict(
            context.invocation_metadata()
        )

        self.request = request

        return pb.SchedulePageResponse(
            schedules=[schedule_item()],
            page=request.page,
            size=request.size,
            total_elements=1,
            total_pages=1,
            checked_at=CHECKED_AT,
        )


    async def GetSchedule(
        self,
        request,
        context,
    ):

        if request.schedule_id == 999:

            await context.abort(
                grpc.StatusCode.PERMISSION_DENIED,
                "Access denied",
            )

        return pb.ScheduleResponse(
            schedule=schedule_item(),
            checked_at=CHECKED_AT,
        )


# =====================================
# 테스트 전용 gRPC Command Server
# =====================================

class TestCommandServicer(
    pb_grpc.ScheduleCommandServiceServicer
):

    __test__ = False


    def __init__(self):

        self.create_requests = []

        self.cancel_requests = []

        self.metadata = None


    async def CreateSchedule(
        self,
        request,
        context,
    ):

        self.metadata = dict(
            context.invocation_metadata()
        )

        self.create_requests.append(request)

        if request.work_order_id == 999:

            await context.abort(
                grpc.StatusCode.DEADLINE_EXCEEDED,
                "Test timeout",
            )

        return pb.ScheduleCommandResponse(
            schedule=schedule_item(
                "CONFIRMED"
            ),

            processed_at=CHECKED_AT,
        )


    async def CancelSchedule(
        self,
        request,
        context,
    ):

        self.cancel_requests.append(request)

        return pb.ScheduleCommandResponse(
            schedule=schedule_item(
                "CANCELLED"
            ),

            processed_at=CANCELLED_AT,
        )


# =====================================
# 11. 실제 Python gRPC 채널 연동
# =====================================

@pytest.mark.asyncio
async def test_real_grpc_query_channel(
    settings,
):

    servicer = TestQueryServicer()

    server = grpc.aio.server()

    pb_grpc.add_ScheduleQueryServiceServicer_to_server(
        servicer,
        server,
    )

    port = server.add_insecure_port(
        "127.0.0.1:0"
    )

    await server.start()

    try:

        settings.workorder_grpc_target = (
            f"127.0.0.1:{port}"
        )

        result = await executor.execute_booking_query(
            "list_schedules",
            headers=make_headers(),
            page=0,
            size=10,
        )

        assert result["ok"] is True

        assert result["data"]["totalElements"] == 1

        assert (
            result["data"]["schedules"][0]["scheduleId"]
            == 32
        )

        assert result["meta"]["sourceService"] == "workorder"

        assert result["meta"]["organizationId"] == 12

        assert result["meta"]["complexId"] == 34

        assert (
            result["meta"]["operation"]
            == "BOOKING_ADMIN_READ"
        )

        assert (
            servicer.metadata["authorization"]
            == "Bearer test-token"
        )

        assert (
            servicer.metadata["x-fixops-service-key"]
            == GRPC_KEY
        )

        assert (
            servicer.metadata["x-organization-id"]
            == "12"
        )

        assert (
            servicer.metadata["x-complex-id"]
            == "34"
        )

        # MCP 인증 키는 Java 서버에 전달하지 않음
        assert (
            "x-fixops-mcp-key"
            not in servicer.metadata
        )

    finally:

        await server.stop(0)


# =====================================
# 12. 실제 gRPC 권한 오류 매핑
# =====================================

@pytest.mark.asyncio
async def test_real_grpc_permission_denied(
    settings,
):

    server = grpc.aio.server()

    pb_grpc.add_ScheduleQueryServiceServicer_to_server(
        TestQueryServicer(),
        server,
    )

    port = server.add_insecure_port(
        "127.0.0.1:0"
    )

    await server.start()

    try:

        settings.workorder_grpc_target = (
            f"127.0.0.1:{port}"
        )

        result = await executor.execute_booking_query(
            "get_schedule",
            headers=make_headers(),
            schedule_id=999,
        )

        assert result["ok"] is False

        assert (
            result["error"]["code"]
            == "ORG_ACCESS_DENIED"
        )

        assert result["error"]["retryable"] is False

    finally:

        await server.stop(0)


# =====================================
# 13. 실제 채널의 예약 등록 및 취소
# =====================================

@pytest.mark.asyncio
async def test_real_grpc_command_channel(
    settings,
):

    servicer = TestCommandServicer()

    server = grpc.aio.server()

    pb_grpc.add_ScheduleCommandServiceServicer_to_server(
        servicer,
        server,
    )

    port = server.add_insecure_port(
        "127.0.0.1:0"
    )

    await server.start()

    try:

        settings.workorder_grpc_target = (
            f"127.0.0.1:{port}"
        )

        create_result = await executor.execute_approved_booking(
            "create_schedule",
            headers=make_headers(),
            confirmation_token=CONFIRMATION_TOKEN,
            idempotency_key=REQUEST_KEY,
            work_order_id=26,
            start_at=START_AT,
            end_at=END_AT,
            reason="방문 요청",
        )

        assert create_result["ok"] is True

        assert (
            create_result["data"]["schedule"]["status"]
            == "CONFIRMED"
        )

        assert (
            create_result["meta"]["operation"]
            == "BOOKING_WRITE"
        )

        cancel_result = await executor.execute_approved_booking(
            "cancel_schedule",
            headers=make_headers(),
            confirmation_token=CONFIRMATION_TOKEN,
            idempotency_key="test-cancel-request-key",
            schedule_id=32,
            reason="일정 변경",
        )

        assert cancel_result["ok"] is True

        assert (
            cancel_result["data"]["schedule"]["status"]
            == "CANCELLED"
        )

        assert len(servicer.create_requests) == 1

        assert len(servicer.cancel_requests) == 1

        create_request = servicer.create_requests[0]

        cancel_request = servicer.cancel_requests[0]

        assert (
            create_request.confirmation_token
            == CONFIRMATION_TOKEN
        )

        assert (
            cancel_request.confirmation_token
            == CONFIRMATION_TOKEN
        )

        assert (
            create_request.idempotency_key
            == REQUEST_KEY
        )

        assert (
            cancel_request.idempotency_key
            == "test-cancel-request-key"
        )

        assert (
            CONFIRMATION_TOKEN
            not in str(create_result)
        )

        assert (
            CONFIRMATION_TOKEN
            not in str(cancel_result)
        )

    finally:

        await server.stop(0)


# =====================================
# 14. 변경 RPC Timeout 이후 자동 재시도 금지
# =====================================

@pytest.mark.asyncio
async def test_command_timeout_requires_reconciliation(
    settings,
):

    servicer = TestCommandServicer()

    server = grpc.aio.server()

    pb_grpc.add_ScheduleCommandServiceServicer_to_server(
        servicer,
        server,
    )

    port = server.add_insecure_port(
        "127.0.0.1:0"
    )

    await server.start()

    try:

        settings.workorder_grpc_target = (
            f"127.0.0.1:{port}"
        )

        result = await executor.execute_approved_booking(
            "create_schedule",
            headers=make_headers(),
            confirmation_token=CONFIRMATION_TOKEN,
            idempotency_key=REQUEST_KEY,
            work_order_id=999,
            start_at=START_AT,
            end_at=END_AT,
        )

        assert result["ok"] is False

        assert (
            result["error"]["code"]
            == "DEPENDENCY_TIMEOUT"
        )

        assert result["error"]["retryable"] is False

        assert result["outcomeUnknown"] is True

        # 자동 재시도 없이 단 한 번만 호출
        assert len(servicer.create_requests) == 1

    finally:

        await server.stop(0)


# =====================================
# 15. 변경 RPC 비활성화
# =====================================

@pytest.mark.asyncio
async def test_unregistered_command_rpc(
    settings,
):

    server = grpc.aio.server()

    # Query Service만 등록
    pb_grpc.add_ScheduleQueryServiceServicer_to_server(
        TestQueryServicer(),
        server,
    )

    port = server.add_insecure_port(
        "127.0.0.1:0"
    )

    await server.start()

    try:

        settings.workorder_grpc_target = (
            f"127.0.0.1:{port}"
        )

        result = await executor.execute_approved_booking(
            "create_schedule",
            headers=make_headers(),
            confirmation_token=CONFIRMATION_TOKEN,
            idempotency_key=REQUEST_KEY,
            work_order_id=26,
            start_at=START_AT,
            end_at=END_AT,
        )

        assert result["ok"] is False

        assert (
            result["error"]["code"]
            == "DEPENDENCY_UNAVAILABLE"
        )

        assert result["error"]["retryable"] is False

    finally:

        await server.stop(0)