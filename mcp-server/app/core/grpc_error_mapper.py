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
    grpc.StatusCode.DEADLINE_EXCEEDED: ("DEPENDENCY_TIMEOUT", True),
    #grpc.StatusCode.DEADLINE_EXCEEDED: ("DEPENDENCY_UNAVAILABLE", True),
    grpc.StatusCode.FAILED_PRECONDITION: ("INVALID_STATE_TRANSITION", False),
    grpc.StatusCode.ABORTED: ("RESOURCE_LOCK_CONFLICT", True),
    grpc.StatusCode.INTERNAL: ("INTERNAL_ERROR", False),
    grpc.StatusCode.UNIMPLEMENTED: ("DEPENDENCY_UNAVAILABLE", False),
}


# Java Server에서 반환할 수 있는 세부 오류 코드
ALLOWED_TRAILER_CODES = {
    grpc.StatusCode.INVALID_ARGUMENT: {
        "INVALID_INPUT",
    },
    grpc.StatusCode.UNAUTHENTICATED: {
        "UNAUTHENTICATED",
        "SESSION_NOT_ACTIVE",
    },
    grpc.StatusCode.PERMISSION_DENIED: {
        "ORG_ACCESS_DENIED",
    },
    grpc.StatusCode.NOT_FOUND: {
        "RESOURCE_NOT_FOUND",
    },
    grpc.StatusCode.FAILED_PRECONDITION: {
        "BOOKING_CONFLICT",
        "INVALID_STATE_TRANSITION",
        "IDEMPOTENCY_KEY_REUSE",
    },
    grpc.StatusCode.ABORTED: {
        "RESOURCE_LOCK_CONFLICT",
        "RESOURCE_VERSION_CONFLICT",
    },
    grpc.StatusCode.RESOURCE_EXHAUSTED: {
        "RATE_LIMITED",
    },
    grpc.StatusCode.UNAVAILABLE: {
        "SESSION_STORE_UNAVAILABLE",
        "DEPENDENCY_UNAVAILABLE",
        "AI_PROVIDER_UNAVAILABLE",
    },
}

def map_grpc_error(
    *,
    exc: grpc.RpcError,
    tool_name: str,
    trace_id: str,
) -> ToolFailure:
    status_code = exc.code()

#     if status_code not in GRPC_ERROR_CODES:
#         raise ValueError(
#             f"Unsupported gRPC status: {status_code.name}"
#         ) from exc

#     code, retryable = GRPC_ERROR_CODES[status_code]

    # 기본 오류 코드 변환
    code, retryable = GRPC_ERROR_CODES.get(
        status_code,
        ("INTERNAL_ERROR", False),
    )


    # Java Server에서 전달한 Trailer 확인
    trailing_metadata = exc.trailing_metadata()

    if trailing_metadata is not None:

        allowed_codes = ALLOWED_TRAILER_CODES.get(
            status_code,
            set(),
        )

        for key, value in trailing_metadata:

            if (
                key == "fixops-error-code"
                and isinstance(value, str)
                and value in allowed_codes
            ):

                code = value
                break


    return build_tool_failure(
        tool_name=tool_name,
        code=code,
        retryable=retryable,
        trace_id=trace_id,
    )