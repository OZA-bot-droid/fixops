import httpx
import pytest

from app.core.tool_error_mapper import map_http_error


def make_status_error(status_code: int) -> httpx.HTTPStatusError:
    request = httpx.Request(
        "GET",
        "http://localhost:8082/api/assets/100",
    )

    response = httpx.Response(
        status_code=status_code,
        request=request,
    )

    try:
        response.raise_for_status()
    except httpx.HTTPStatusError as exc:
        return exc

    raise AssertionError("Expected HTTPStatusError")


@pytest.mark.parametrize(
    "status_code, expected_code, expected_retryable",
    [
        (400, "INVALID_INPUT", False),
        (401, "UNAUTHENTICATED", False),
        (403, "ORG_ACCESS_DENIED", False),
        (404, "RESOURCE_NOT_FOUND", False),
        (429, "RATE_LIMITED", True),
        (500, "DEPENDENCY_UNAVAILABLE", True),
        (502, "DEPENDENCY_UNAVAILABLE", True),
        (503, "DEPENDENCY_UNAVAILABLE", True),
        (504, "DEPENDENCY_UNAVAILABLE", True),
    ],
)
def test_http_status_error_mapping(
    status_code,
    expected_code,
    expected_retryable,
):
    error = make_status_error(status_code)

    result = map_http_error(
        exc=error,
        tool_name="get_asset_info",
        trace_id="test-trace-001",
    )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is expected_retryable
    assert result.tool_name == "get_asset_info"
    assert result.trace_id == "test-trace-001"


def test_connection_error_mapping():
    request = httpx.Request(
        "GET",
        "http://localhost:8082/api/assets/100",
    )

    error = httpx.ConnectError(
        "Connection refused",
        request=request,
    )

    result = map_http_error(
        exc=error,
        tool_name="get_asset_info",
        trace_id="test-trace-002",
    )

    assert result.error.code == "DEPENDENCY_UNAVAILABLE"
    assert result.error.retryable is True


def test_timeout_error_mapping():
    request = httpx.Request(
        "GET",
        "http://localhost:8082/api/assets/100",
    )

    error = httpx.ReadTimeout(
        "Read timed out",
        request=request,
    )

    result = map_http_error(
        exc=error,
        tool_name="get_asset_info",
        trace_id="test-trace-003",
    )

    assert result.error.code == "DEPENDENCY_UNAVAILABLE"
    assert result.error.retryable is True


def test_business_conflict_is_not_misclassified():
    error = make_status_error(409)

    with pytest.raises(ValueError, match="Unsupported upstream"):
        map_http_error(
            exc=error,
            tool_name="get_asset_info",
            trace_id="test-trace-004",
        )


def test_mapped_error_serialization():
    error = make_status_error(503)

    result = map_http_error(
        exc=error,
        tool_name="get_asset_info",
        trace_id="test-trace-005",
    )

    assert result.model_dump(mode="json", by_alias=True) == {
        "ok": False,
        "error": {
            "code": "DEPENDENCY_UNAVAILABLE",
            "retryable": True,
        },
        "toolName": "get_asset_info",
        "traceId": "test-trace-005",
    }