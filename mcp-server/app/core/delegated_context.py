"""Validate service identity and extract request-scoped delegated credentials."""
import hmac
from mcp.server.mcpserver import Context
from app.core.config import get_settings

def delegated_headers(ctx: Context) -> tuple[dict[str, str], dict[str, int]] | None:
    """검증된 AI Service 요청의 토큰 및 조직 범위를 업무 서비스로 전달"""

    incoming = ctx.headers or {}
    service_key = get_settings().mcp_service_key
    supplied_key = incoming.get("x-fixops-mcp-key", "")
    bearer = incoming.get("authorization", "")
    organization_id = incoming.get("x-organization-id", "")
    complex_id = incoming.get("x-complex-id", "")

    if (
        len(service_key.encode("utf-8")) < 43
        or not hmac.compare_digest(
            service_key.encode("utf-8"),
            supplied_key.encode("utf-8")
        )
    ):
        return None

    if not bearer.startswith("Bearer ") or not bearer[7:].strip():
        return None

    try:
        org = int(organization_id)
        complex_value = int(complex_id) if complex_id else None

    except (ValueError, TypeError):
        return None

    if org <= 0 or (complex_value is not None and complex_value <= 0):
        return None

    params = {"organizationId": org}
    if complex_value is not None:
        params["complexId"] = complex_value

    # JWT 유효성과 접근 권한은 원본 업무 서비스와 Member가 최종 검증
    return {"Authorization": bearer}, params
