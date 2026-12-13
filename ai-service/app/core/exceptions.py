"""사용자 정의 예외(Custom Exception)"""

from fastapi import HTTPException


# Exception : Python 기본 예외 클래스
class MCPConnectionError(Exception):
    # 클래스의 목적을 설명하는 docstring
    """MCP server connection error"""


class AIProviderUnavailableError(Exception):
    """LLM provider connection or response error"""


class LookupUnavailable(HTTPException):
    """A denied target or rejected lookup condition; never a successful result."""

    def __init__(self, status_code: int, *, tool_name: str | None = None):
        super().__init__(status_code=status_code, detail="Business lookup unavailable")
        self.tool_name = tool_name
