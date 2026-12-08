
"""Booking MCP Tool 응답 계약 변환."""

from typing import Any

from app.schemas.tool_result import ToolFailure, ToolSuccess


def to_booking_mcp_result(
    result: ToolSuccess | ToolFailure,
) -> dict[str, Any]:

    # 1. 실패 응답
    # 기존 Inventory Tool과 동일한 구조화 오류 반환
    if isinstance(result, ToolFailure):
        return result.model_dump(
            mode="json",
            by_alias=True,
        )

    # 2. 성공 응답
    data = result.data

    return {
        "ok": True,
        "data": data,
        "meta": {
            "sourceService": "workorder",
            "resourceId": f"workorder:{data['workOrderId']}",
            "checkedAt": data["checkedAt"],
            "visibility": "ORG",
        },
    }
