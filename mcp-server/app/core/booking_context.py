
"""Booking MCP Tool 위임 인증 컨텍스트."""

import hmac
import re

from dataclasses import dataclass, field

from mcp.server.mcpserver import Context

from app.core.config import get_settings


MAX_INT64 = 2**63 - 1


@dataclass(frozen=True)
class BookingContext:

    bearer: str = field(repr=False)
    organization_id: int
    complex_id: int | None = None


def _parse_id(value: str) -> int:

    if not isinstance(value, str):
        raise ValueError("Invalid ID")

    if not re.fullmatch(r"[0-9]{1,19}", value):
        raise ValueError("Invalid ID")

    parsed = int(value)

    if parsed <= 0 or parsed > MAX_INT64:
        raise ValueError("Invalid ID")

    return parsed


def get_booking_context(
    ctx: Context,
) -> BookingContext | None:

    incoming = ctx.headers or {}

    settings = get_settings()

    # 1. AI → MCP 서비스 키 검증
    expected_key = settings.mcp_service_key
    supplied_key = incoming.get(
        "x-fixops-mcp-key",
        "",
    )

    if (
        len(expected_key.encode("utf-8")) < 43
        or not expected_key.isascii()
        or not supplied_key.isascii()
        or not hmac.compare_digest(
            expected_key.encode("utf-8"),
            supplied_key.encode("utf-8"),
        )
    ):
        return None

    # 2. 사용자 JWT 전달 형식 검증
    bearer = incoming.get("authorization", "")

    if (
        not bearer.startswith("Bearer ")
        or not bearer[7:].strip()
        or not bearer.isascii()
        or any(c.isspace() for c in bearer[7:])
    ):
        return None

    # 3. 조직 및 단지 범위 검증
    try:
        organization_id = _parse_id(
            incoming.get("x-organization-id", ""),
        )

        raw_complex_id = incoming.get(
            "x-complex-id",
            "",
        )

        complex_id = (
            _parse_id(raw_complex_id)
            if raw_complex_id
            else None
        )

    except (ValueError, TypeError):
        return None

    # 4. 위임 컨텍스트 반환
    return BookingContext(
        bearer=bearer,
        organization_id=organization_id,
        complex_id=complex_id,
    )
