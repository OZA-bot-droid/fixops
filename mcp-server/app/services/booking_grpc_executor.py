import re
from typing import Any
from uuid import uuid4

import grpc

# Client 실행, 채널 생성, 위임 인증 및 Tool 응답 구성을 담당
from app.clients.booking_grpc_client import (
    BookingGrpcClient,
    QUERY_RPCS,
    COMMAND_RPCS,
    build_query_request,
    build_command_request,
)

from app.clients.schedule_grpc_client import build_metadata

from app.core.booking_grpc_adapter import BookingResponseError

from app.core.config import get_settings
from app.core.workorder_resource_labels import enrich_resource_labels

from app.core.delegation import (
    DelegatedContext,
    parse_delegation,
)

from app.core.grpc_error_mapper import map_grpc_error

from fixops.schedule.v1 import schedule_pb2_grpc


# 기존 Java 예약 권한 명칭에 맞춘 응답 분류
BOOKING_OPERATIONS = {
    "list_schedules": "BOOKING_ADMIN_READ",
    "list_my_schedules": "BOOKING_STAFF_READ",
    "list_requested_schedules": "BOOKING_REQUESTED_READ",
    "get_schedule": "BOOKING_READ",
    "get_work_order_schedules": "BOOKING_STAFF_READ",
    "get_report_booking_context": "BOOKING_READ",
    "get_report_booking_history": "BOOKING_READ",
    "get_closed_days": "BOOKING_READ",
    "create_schedule": "BOOKING_WRITE",
    "cancel_schedule": "BOOKING_WRITE",
}


CHANNEL_OPTIONS = (
    ("grpc.enable_http_proxy", 0),
    ("grpc.max_receive_message_length", 512 * 1024),
)


def error_result(
    code: str,
    retryable: bool = False,
    *,
    outcome_unknown: bool = False,
) -> dict[str, Any]:

    result = {
        "ok": False,
        "error": {
            "code": code,
            "retryable": retryable,
        },
    }

    # 예약 등록 또는 취소가 처리된 이후
    # 응답만 실패했을 가능성이 있는 상태
    if outcome_unknown:

        result["outcomeUnknown"] = True

    return result


def validate_target(target: str) -> str:

    if not isinstance(target, str):

        raise ValueError("Invalid gRPC target")

    match = re.fullmatch(
        r"(?:workorder|localhost|127\.0\.0\.1):([0-9]{1,5})",
        target,
    )

    if (
        match is None
        or not 1 <= int(match[1]) <= 65535
    ):

        raise ValueError("Invalid internal gRPC target")

    return target


def resource_id(
    operation: str,
    request,
    data: dict,
) -> str:

    if operation == "create_schedule":

        return str(
            data["schedule"]["scheduleId"]
        )

    if operation in {
        "get_schedule",
        "cancel_schedule",
    }:

        return str(request.schedule_id)

    if operation == "get_work_order_schedules":

        return str(request.work_order_id)

    if operation in {
        "get_report_booking_context",
        "get_report_booking_history",
    }:

        return str(request.report_id)

    if operation == "get_closed_days":

        return f"{request.year:04d}-{request.month:02d}"

    return "schedules"


def success_result(
    operation: str,
    request,
    data: dict,
    context: DelegatedContext,
) -> dict:

    return {
        "ok": True,
        "data": data,
        "meta": {
            "sourceService": "workorder",

            "visibility": (
                "complex"
                if context.complex_id is not None
                else "organization"
            ),

            "resourceId": resource_id(
                operation,
                request,
                data,
            ),

            "checkedAt": (
                data.get("checkedAt")
                or data.get("processedAt")
            ),

            "organizationId": context.organization_id,

            "complexId": context.complex_id,

            "operation": BOOKING_OPERATIONS[operation],
        },
    }


async def _execute_rpc(
    *,
    operation: str,
    request,
    context: DelegatedContext,
    settings,
    command: bool,
) -> dict:

    trace_id = str(uuid4())

    # 실제 변경 RPC 호출 시도 여부
    dispatched = False

    try:

        # 채널 생성 이전에 서비스 인증 정보 검증
        build_metadata(
            context,
            settings.workorder_grpc_service_key,
        )

        target = validate_target(
            settings.workorder_grpc_target
        )

    except (
        ValueError,
        TypeError,
        AttributeError,
    ):

        return error_result(
            "DEPENDENCY_UNAVAILABLE",
            retryable=not command,
        )

    try:

        async with grpc.aio.insecure_channel(
            target,
            options=CHANNEL_OPTIONS,
        ) as channel:

            if command:

                query_stub = None

                command_stub = (
                    schedule_pb2_grpc
                    .ScheduleCommandServiceStub(channel)
                )

            else:

                query_stub = (
                    schedule_pb2_grpc
                    .ScheduleQueryServiceStub(channel)
                )

                command_stub = None

            client = BookingGrpcClient(
                query_stub=query_stub,
                command_stub=command_stub,
                timeout=settings.workorder_grpc_timeout_seconds,
            )

            if command:

                dispatched = True

                data = await client.command(
                    operation,
                    request,
                    context=context,
                    service_key=settings.workorder_grpc_service_key,
                )

            else:

                data = await client.query(
                    operation,
                    request,
                    context=context,
                    service_key=settings.workorder_grpc_service_key,
                )

        if not command:
            await enrich_resource_labels(data, context, settings)
        return success_result(
            operation,
            request,
            data,
            context,
        )

    except grpc.RpcError as exc:

        failure = map_grpc_error(
            exc=exc,
            tool_name=operation,
            trace_id=trace_id,
        )

        return error_result(
            code=failure.error.code,

            # 변경 요청은 자동 재시도를 허용하지 않는다.
            retryable=(
                False
                if command
                else failure.error.retryable
            ),

            # Java 서비스가 변경을 완료한 뒤 최신 조회에서
            # 실패했을 가능성까지 보수적으로 고려한다.
            outcome_unknown=command and dispatched,
        )

    except (
        BookingResponseError,
        ValueError,
        TypeError,
        KeyError,
        AttributeError,
    ):

        return error_result(
            "DEPENDENCY_UNAVAILABLE",
            retryable=False,
            outcome_unknown=command and dispatched,
        )


# 조회 전용 MCP Tool 실행
async def execute_booking_query(
    operation: str,
    *,
    headers,
    **arguments,
) -> dict:

    settings = get_settings()

    context = parse_delegation(
        headers,
        settings.mcp_service_key,
    )

    if context is None:

        return error_result("UNAUTHENTICATED")

    if (
        not settings.workorder_grpc_enabled
        or not settings.booking_tools_enabled
    ):

        return error_result(
            "DEPENDENCY_UNAVAILABLE",
            retryable=True,
        )

    if operation not in QUERY_RPCS:

        return error_result("INVALID_INPUT")

    try:

        request = build_query_request(
            operation,
            **arguments,
        )

    except (
        ValueError,
        TypeError,
        OverflowError,
    ):

        return error_result("INVALID_INPUT")

    return await _execute_rpc(
        operation=operation,
        request=request,
        context=context,
        settings=settings,
        command=False,
    )


# 주의:
# 실제 사용자 승인 처리 서버가 호출할 내부 함수이다.
# MCP Tool로 등록하지 않는다.
async def execute_approved_booking(
    operation: str,
    *,
    headers,
    confirmation_token: str,
    idempotency_key: str,
    **arguments,
) -> dict:

    settings = get_settings()

    context = parse_delegation(
        headers,
        settings.mcp_service_key,
    )

    if context is None:

        return error_result("UNAUTHENTICATED")

    if (
        not settings.workorder_grpc_enabled
        or not settings.booking_tools_enabled
    ):

        return error_result(
            "DEPENDENCY_UNAVAILABLE",
            retryable=False,
        )

    if operation not in COMMAND_RPCS:

        return error_result("INVALID_INPUT")

    if (
        not isinstance(confirmation_token, str)
        or not confirmation_token.strip()
    ):

        return error_result("ORG_ACCESS_DENIED")

    try:

        request = build_command_request(
            operation,
            confirmation_token=confirmation_token,
            idempotency_key=idempotency_key,
            **arguments,
        )

    except (
        ValueError,
        TypeError,
        OverflowError,
    ):

        return error_result("INVALID_INPUT")

    return await _execute_rpc(
        operation=operation,
        request=request,
        context=context,
        settings=settings,
        command=True,
    )