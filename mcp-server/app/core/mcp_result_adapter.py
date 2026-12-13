"""
MCP Tool 동작	            SDK가 처리하는 방식
정상 데이터를 return          정상 Tool 결과
오류 데이터를 단순히 return	오류 내용이어도 정상 결과로 처리될 수 있음
ToolError 발생	            isError: true인 Tool 결과
예상하지 못한 예외 발생	    내부 상세 내용을 숨긴 오류 결과

MCP 응답 변환 함수
"""

import json
from functools import wraps
from typing import Any

from mcp.server.mcpserver.exceptions import ToolError

from app.schemas.tool_result import ToolFailure, ToolSuccess, ToolSuccessWithMeta


def to_mcp_result(
    result: ToolSuccess | ToolFailure,
) -> dict[str, Any]:
    if isinstance(result, ToolFailure):
        error_data = result.model_dump(
            mode="json",
            by_alias=True,
        )

        raise ToolError(
            json.dumps(
                error_data,
                ensure_ascii=False,
            )
        )

    return result.model_dump(
        mode="json",
        by_alias=True,
    )


def adapt_tool_result(tool):
    """공통 Tool 응답을 MCP SDK의 결과 형식으로 변환한다."""

    @wraps(tool)
    async def wrapped(*args, **kwargs):
        result = await tool(*args, **kwargs)

        if result["ok"] is True:
            model = ToolSuccessWithMeta if "meta" in result else ToolSuccess
            return to_mcp_result(model.model_validate(result))

        return to_mcp_result(
            ToolFailure.model_validate(result)
        )

    return wrapped
