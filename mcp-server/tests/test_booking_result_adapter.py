# Booking 응답 Adapter 테스트

from app.core.booking_result_adapter import to_booking_mcp_result

from app.schemas.tool_result import (
    build_tool_success,
    build_tool_failure,
)


def test_booking_success_result():

    result = build_tool_success(
        tool_name="get_available_slots",
        data={
            "workOrderId": 26,
            "date": "2026-12-09",
            "checkedAt": "2026-12-08T03:10:40Z",
            "slots": [],
        },
        trace_id="test-trace-001",
    )

    response = to_booking_mcp_result(result)

    assert response["ok"] is True
    assert response["data"]["workOrderId"] == 26
    assert response["data"]["slots"] == []

    assert response["meta"] == {
        "sourceService": "workorder",
        "resourceId": "workorder:26",
        "checkedAt": "2026-12-08T03:10:40Z",
        "visibility": "ORG",
    }


def test_booking_failure_result():

    result = build_tool_failure(
        tool_name="get_available_slots",
        code="ORG_ACCESS_DENIED",
        retryable=False,
        trace_id="test-trace-002",
    )

    response = to_booking_mcp_result(result)

    assert response["ok"] is False

    assert response["error"] == {
        "code": "ORG_ACCESS_DENIED",
        "retryable": False,
    }

    assert response["toolName"] == "get_available_slots"
    assert response["traceId"] == "test-trace-002"
