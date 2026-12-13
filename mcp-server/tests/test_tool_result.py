import pytest
from pydantic import ValidationError

from app.schemas.tool_result import (
    ToolErrorDetail,
    ToolFailure,
    ToolSuccess,
    build_tool_failure,
    build_tool_success,
)


def test_build_tool_failure():
    result = build_tool_failure(
        tool_name="get_available_slots",
        code="DEPENDENCY_UNAVAILABLE",
        retryable=True,
        trace_id="test-trace-001",
    )

    data = result.model_dump(
        mode="json",
        by_alias=True,
    )

    assert data == {
        "ok": False,
        "error": {
            "code": "DEPENDENCY_UNAVAILABLE",
            "retryable": True,
        },
        "toolName": "get_available_slots",
        "traceId": "test-trace-001",
    }


def test_tool_failure_not_retryable():
    result = build_tool_failure(
        tool_name="get_asset_info",
        code="ORG_ACCESS_DENIED",
        retryable=False,
        trace_id="test-trace-002",
    )

    assert result.error.retryable is False
    assert result.error.code == "ORG_ACCESS_DENIED"


def test_tool_failure_rejects_success_value():
    with pytest.raises(ValidationError):
        ToolFailure(
            ok=True,
            error=ToolErrorDetail(
                code="DEPENDENCY_UNAVAILABLE",
                retryable=True,
            ),
            toolName="get_available_slots",
            traceId="test-trace-003",
        )


def test_tool_failure_requires_tool_name():
    with pytest.raises(ValidationError):
        build_tool_failure(
            tool_name="",
            code="DEPENDENCY_UNAVAILABLE",
            retryable=True,
            trace_id="test-trace-004",
        )


def test_tool_failure_rejects_unknown_fields():
    with pytest.raises(ValidationError):
        ToolFailure.model_validate(
            {
                "ok": False,
                "error": {
                    "code": "DEPENDENCY_UNAVAILABLE",
                    "retryable": True,
                },
                "toolName": "get_available_slots",
                "traceId": "test-trace-005",
                "unexpectedField": "value",
            }
        )

# 정상 응답 생성 테스트
def test_build_tool_success():
    result = build_tool_success(
        tool_name="get_asset_info",
        data={
            "id": 100,
            "name": "Test Asset",
        },
        trace_id="test-trace-001",
    )

    assert result.model_dump(
        mode="json",
        by_alias=True,
    ) == {
        "ok": True,
        "data": {
            "id": 100,
            "name": "Test Asset",
        },
        "toolName": "get_asset_info",
        "traceId": "test-trace-001",
    }

# 정상 응답에서 ok=False 거부
def test_tool_success_rejects_false():
    with pytest.raises(ValidationError):
        ToolSuccess(
            ok=False,
            data={"id": 100},
            toolName="get_asset_info",
            traceId="test-trace-002",
        )

# 빈 Tool 이름 거부
def test_tool_success_requires_tool_name():
    with pytest.raises(ValidationError):
        build_tool_success(
            tool_name="",
            data={"id": 100},
            trace_id="test-trace-003",
        )

# 정의되지 않은 필드 거부
def test_tool_success_rejects_unknown_fields():
    with pytest.raises(ValidationError):
        ToolSuccess.model_validate(
            {
                "ok": True,
                "data": {"id": 100},
                "toolName": "get_asset_info",
                "traceId": "test-trace-004",
                "unexpectedField": "value",
            }
        )

# 중첩 데이터 검증
def test_tool_success_nested_data():
    result = build_tool_success(
        tool_name="search_assets",
        data={
            "items": [
                {"id": 100, "name": "Pump A"},
                {"id": 101, "name": "Pump B"},
            ],
            "total": 2,
        },
        trace_id="test-trace-005",
    )

    data = result.model_dump(mode="json", by_alias=True)

    assert len(data["data"]["items"]) == 2
    assert data["data"]["total"] == 2
