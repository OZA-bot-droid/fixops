import grpc

from app.core.delegation import DelegatedContext

# Proto 기반 gRPC 요청 및 응답 처리
from app.clients.schedule_grpc_client import ScheduleGrpcClient
# gRPC 오류를 FixOps 공통 오류로 변환
from app.core.grpc_error_mapper import map_grpc_error
from app.schemas.tool_result import (
    ToolFailure,
    ToolSuccess,
    build_tool_success,
    build_tool_failure,
)


# gRPC Client 실행과 결과 변환 담당
async def execute_grpc_tool(
    *,
    grpc_client: ScheduleGrpcClient,
    work_order_id: int,
    target_date: str,
    context: DelegatedContext,
    service_key: str,
    trace_id: str,
    complex_id: int | None = None,
) -> ToolSuccess | ToolFailure:
    tool_name = "get_available_slots"

    try:
        # Java gRPC Server 호출
        response = await grpc_client.get_available_slots(
            work_order_id=work_order_id,
            target_date=target_date,
            context=context,
            service_key=service_key,
        )


    except grpc.RpcError as exc:
        # gRPC 오류 변환
        return map_grpc_error(
            exc=exc,
            tool_name=tool_name,
            trace_id=trace_id,
        )

    except ValueError:
        # Client 요청값 검증 오류
        return build_tool_failure(
            tool_name=tool_name,
            code="INVALID_INPUT",
            retryable=False,
            trace_id=trace_id,
        )

    # gRPC 응답을 FixOps Tool 응답 데이터로 변환
    data = {
        "workOrderId": response.work_order_id,
        "date": response.date,
        "timeZone": response.time_zone,
        "durationMinutes": response.duration_minutes,
        "slotIntervalMinutes": response.slot_interval_minutes,
        "unavailableReason": response.unavailable_reason or None,
        "slots": [
            {
                "slotId": slot.slot_id,
                "startAt": slot.start_at,
                "endAt": slot.end_at,
            }
            for slot in response.slots
        ],
        "checkedAt": response.checked_at,
    }

    return build_tool_success(
        tool_name=tool_name,
        data=data,
        trace_id=trace_id,
    )