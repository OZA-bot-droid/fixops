"""Read-only booking availability MCP adapter.

No mutation or REST fallback.
"""

from datetime import date
import re
from typing import Annotated, Any
from uuid import uuid4

import grpc

from pydantic import Field
from mcp.server.mcpserver import Context

from app.core.config import get_settings
from app.core.mcp_result_adapter import adapt_tool_result
from app.core.delegation import parse_delegation
from app.core.grpc_error_mapper import map_grpc_error

from app.clients.schedule_grpc_client import (
    ScheduleGrpcClient,
    build_metadata,
)

from app.services.schedule_grpc_executor import execute_grpc_tool
from app.schemas.tool_result import ToolFailure, build_tool_success, build_tool_failure

from fixops.schedule.v1 import schedule_pb2_grpc
from app.tools.booking_extended import register_extended

MAX_INT64 = 2**63 - 1


# Booking MCP 오류 응답
def _error(
    code: str,
    *,
    trace_id: str,
    retryable: bool = False,
) -> dict[str, Any]:

    return build_tool_failure(
        tool_name="get_available_slots",
        code=code,
        retryable=retryable,
        trace_id=trace_id,
    ).model_dump(by_alias=True)


# 예약 가능 시간 조회 실행
async def execute_booking(
    work_order_id: int,
    target_date: str,
    headers,
) -> dict[str, Any]:

    trace_id = str(uuid4())
    settings = get_settings()

    # 1. 위임 인증 검증
    context = parse_delegation(
        headers,
        settings.mcp_service_key,
    )

    if context is None:
        return _error("UNAUTHENTICATED", trace_id=trace_id)

    # 2. Booking 및 gRPC 활성화 여부 확인
    if (
        not settings.workorder_grpc_enabled
        or not settings.booking_tools_enabled
    ):
        return _error(
            "DEPENDENCY_UNAVAILABLE",
            trace_id=trace_id,
            retryable=True,
        )

    # 3. 요청값 검증
    if (
        type(work_order_id) is not int
        or not 0 < work_order_id <= MAX_INT64
        or not isinstance(target_date, str)
        or not re.fullmatch(
            r"[0-9]{4}-[0-9]{2}-[0-9]{2}",
            target_date,
        )
    ):
        return _error("INVALID_INPUT", trace_id=trace_id)

    try:
        date.fromisoformat(target_date)

    except ValueError:
        return _error("INVALID_INPUT", trace_id=trace_id)

    try:

        # 4. gRPC 서비스 인증 설정 검증
        service_key = settings.workorder_grpc_service_key

        build_metadata(
            context,
            service_key,
        )

        target = settings.workorder_grpc_target

        match = re.fullmatch(
            r"(?:workorder|localhost|127\.0\.0\.1):([0-9]{1,5})",
            target,
        )

        if (
            not match
            or not 1 <= int(match[1]) <= 65535
        ):
            raise ValueError(
                "Invalid internal gRPC target"
            )

        # 5. gRPC Channel 생성 및 RPC 실행
        async with grpc.aio.insecure_channel(
            target,
            options=(
                ("grpc.enable_http_proxy", 0),
                (
                    "grpc.max_receive_message_length",
                    512 * 1024,
                ),
            ),
        ) as channel:

            stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
                channel,
            )

            grpc_client = ScheduleGrpcClient(stub)

            result = await execute_grpc_tool(
                grpc_client=grpc_client,
                work_order_id=work_order_id,
                target_date=target_date,
                context=context,
                service_key=service_key,
                trace_id=trace_id,
            )

        # 6. gRPC 오류 응답 유지
        if isinstance(result, ToolFailure):

            return _error(
                result.error.code,
                trace_id=trace_id,
                retryable=result.error.retryable,
            )

        # 7. AI에 전달할 응답 구성
        data = dict(result.data)

        # 내부 Slot ID는 AI에 노출하지 않음
        data["slots"] = [
            {
                "startAt": slot["startAt"],
                "endAt": slot["endAt"],
            }
            for slot in data["slots"]
        ]

        # 8. MCP 성공 응답
        return build_tool_success(
            tool_name="get_available_slots",
            trace_id=trace_id,
            data=data,
            meta={
                "sourceService": "workorder",
                "visibility": (
                    "complex"
                    if context.complex_id is not None
                    else "organization"
                ),
                "resourceId": str(work_order_id),
                "checkedAt": data["checkedAt"],
                "organizationId": context.organization_id,
                "complexId": context.complex_id,
                "operation": "BOOKING_WRITE",
            },
        ).model_dump(by_alias=True)

    except grpc.RpcError as exc:

        failure = map_grpc_error(
            exc=exc,
            tool_name="get_available_slots",
            trace_id=trace_id,
        )

        return _error(
            failure.error.code,
            trace_id=trace_id,
            retryable=failure.error.retryable,
        )

    except (
        ValueError,
        TypeError,
        KeyError,
        AttributeError,
    ):
        return _error(
            "DEPENDENCY_UNAVAILABLE",
            trace_id=trace_id,
            retryable=True,
        )


# MCP Tool 등록
def register(mcp: Any) -> None:

    @mcp.tool()
    @adapt_tool_result
    async def get_available_slots(
        workOrderId: Annotated[
            int,
            Field(
                gt=0,
                le=MAX_INT64,
                strict=True,
            ),
        ],
        date: Annotated[
            str,
            Field(
                pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$",
            ),
        ],
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """
        조회 권한이 있는 작업의 방문 가능 시간 후보를 조회한다.
        예약 등록 및 확정은 수행하지 않는다.
        """

        return await execute_booking(
            work_order_id=workOrderId,
            target_date=date,
            headers=ctx.headers,
        )

    # 3-3 확장 예약 조회 Tool 등록
    register_extended(mcp)
