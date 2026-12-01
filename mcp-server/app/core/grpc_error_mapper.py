import grpc

from app.schemas.tool_result import (
    ToolFailure,
    build_tool_failure,
)


GRPC_ERROR_CODES: dict[grpc.StatusCode, tuple[str, bool]] = {
    grpc.StatusCode.INVALID_ARGUMENT: ("INVALID_INPUT", False),
    grpc.StatusCode.UNAUTHENTICATED: ("UNAUTHENTICATED", False),
    grpc.StatusCode.PERMISSION_DENIED: ("ORG_ACCESS_DENIED", False),
    grpc.StatusCode.NOT_FOUND: ("RESOURCE_NOT_FOUND", False),
    grpc.StatusCode.RESOURCE_EXHAUSTED: ("RATE_LIMITED", True),
    grpc.StatusCode.UNAVAILABLE: ("DEPENDENCY_UNAVAILABLE", True),
    grpc.StatusCode.DEADLINE_EXCEEDED: ("DEPENDENCY_UNAVAILABLE", True),
}


def map_grpc_error(
    *,
    exc: grpc.RpcError,
    tool_name: str,
    trace_id: str,
) -> ToolFailure:
    status_code = exc.code()

    if status_code not in GRPC_ERROR_CODES:
        raise ValueError(
            f"Unsupported gRPC status: {status_code.name}"
        ) from exc

    code, retryable = GRPC_ERROR_CODES[status_code]

    return build_tool_failure(
        tool_name=tool_name,
        code=code,
        retryable=retryable,
        trace_id=trace_id,
    )