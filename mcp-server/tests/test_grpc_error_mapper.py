from unittest.mock import Mock

import grpc
import pytest

from app.core.grpc_error_mapper import map_grpc_error


@pytest.mark.parametrize(
    "status_code, expected_code, retryable",
    [
        (grpc.StatusCode.INVALID_ARGUMENT, "INVALID_INPUT", False),
        (grpc.StatusCode.UNAUTHENTICATED, "UNAUTHENTICATED", False),
        (grpc.StatusCode.PERMISSION_DENIED, "ORG_ACCESS_DENIED", False),
        (grpc.StatusCode.NOT_FOUND, "RESOURCE_NOT_FOUND", False),
        (grpc.StatusCode.RESOURCE_EXHAUSTED, "RATE_LIMITED", True),
        (grpc.StatusCode.UNAVAILABLE, "DEPENDENCY_UNAVAILABLE", True),
        (grpc.StatusCode.DEADLINE_EXCEEDED, "DEPENDENCY_UNAVAILABLE", True),
    ],
)
def test_grpc_error_mapping(
        status_code,
        expected_code,
        retryable
):
    error = Mock(spec=grpc.aio.AioRpcError)
    error.code.return_value = status_code
    error.trailing_metadata.return_value = None

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-001",
    )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is retryable
    assert result.tool_name == "get_available_slots"


def test_unsupported_grpc_status():
    error = Mock(spec=grpc.aio.AioRpcError)

    error.code.return_value = (
        grpc.StatusCode.FAILED_PRECONDITION
    )

    error.trailing_metadata.return_value = None

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-002",
    )

    assert result.ok is False
    assert result.error.code == "INVALID_STATE_TRANSITION"
    assert result.error.retryable is False

def test_grpc_error_serialization():
    error = Mock(spec=grpc.aio.AioRpcError)
    error.code.return_value = grpc.StatusCode.UNAVAILABLE
    error.trailing_metadata.return_value = None

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-003",
    )

    assert result.model_dump(mode="json", by_alias=True) == {
        "ok": False,
        "error": {
            "code": "DEPENDENCY_UNAVAILABLE",
            "retryable": True,
        },
        "toolName": "get_available_slots",
        "traceId": "test-trace-003",
    }

# 정상적인 Trailer 에러 코드 처리
def test_grpc_error_with_valid_trailer():
    error = Mock(spec=grpc.aio.AioRpcError)

    error.code.return_value = (
        grpc.StatusCode.PERMISSION_DENIED
    )

    error.trailing_metadata.return_value = (
        ("fixops-error-code", "ORG_ACCESS_DENIED"),
    )

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-004",
    )

    assert result.ok is False
    assert result.error.code == "ORG_ACCESS_DENIED"
    assert result.error.retryable is False

# 허용되지 않은 Trailer 에러 코드 처리
def test_grpc_error_with_invalid_trailer():
    error = Mock(spec=grpc.aio.AioRpcError)

    error.code.return_value = (
        grpc.StatusCode.PERMISSION_DENIED
    )

    error.trailing_metadata.return_value = (
        ("fixops-error-code", "UNKNOWN_ERROR_CODE"),
    )

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-005",
    )

    assert result.ok is False
    assert result.error.code == "ORG_ACCESS_DENIED"
    assert result.error.retryable is False

# 정의되지 않은 gRPC 상태 처리
def test_unsupported_grpc_status():
    error = Mock(spec=grpc.aio.AioRpcError)

    error.code.return_value = grpc.StatusCode.DATA_LOSS
    error.trailing_metadata.return_value = None

    result = map_grpc_error(
        exc=error,
        tool_name="get_available_slots",
        trace_id="test-trace-006",
    )

    assert result.ok is False
    assert result.error.code == "INTERNAL_ERROR"
    assert result.error.retryable is False