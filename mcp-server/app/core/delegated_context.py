"""MCP 요청의 위임 인증 정보를 업무 서비스 요청 형식으로 변환."""

from mcp.server.mcpserver import Context

from app.core.config import get_settings
from app.core.delegation import parse_delegation


def delegated_headers(
    ctx: Context,
) -> tuple[dict[str, str], dict[str, int]] | None:
    """검증된 위임 인증 정보로 업무 서비스 요청 Header와 범위를 생성."""

    delegated = parse_delegation(
        ctx.headers,
        get_settings().mcp_service_key,
    )

    if delegated is None:
        return None

    return (
        delegated.authorization_headers(),
        delegated.scope_params(),
    )