"""Agent Tool과 독립적으로 MCP Server 통신 및 공통 응답 검증을 담당"""
import asyncio
import json
import logging
from urllib.parse import urlsplit

import httpx2
from fastapi import HTTPException
from mcp import Client
from mcp.client.streamable_http import streamable_http_client
from opentelemetry.trace import SpanKind

from app.core.config import get_settings
from app.integrations.asset_arguments import validate_asset_arguments
from app.integrations.asset_response import ALLOWED_ASSET_TOOLS, validate_asset_response
from app.integrations.booking_arguments import validate_booking_arguments
from app.integrations.booking_response import (
    ALLOWED_BOOKING_TOOLS,
    validate_booking_response,
)
from app.integrations.inventory_arguments import validate_inventory_arguments
from app.integrations.inventory_response import (
    ALLOWED_INVENTORY_TOOLS,
    validate_inventory_response,
)
from app.integrations.workorder_arguments import validate_workorder_arguments
from app.integrations.workorder_response import (
    ALLOWED_WORKORDER_TOOLS,
    validate_workorder_response,
)
from app.observability.spans import operation_span, trace_headers

logger = logging.getLogger(__name__)


# 로컬 개발 및 Docker Compose에서 허용된 MCP Server Origin
ALLOWED_MCP_ORIGINS = frozenset({
    ("http", "localhost", 8090),
    ("http", "127.0.0.1", 8090),
    ("http", "mcp", 8090),
})


# MCP 응답 Contract에서 허용하는 오류 코드 목록
ERROR_CODES = {
    "INVALID_INPUT",
    "UNAUTHENTICATED",
    "ORG_ACCESS_DENIED",
    "RESOURCE_NOT_FOUND",
    "DEPENDENCY_UNAVAILABLE",
    "DEPENDENCY_TIMEOUT",
    "RATE_LIMITED",
}


BOOKING_ERROR_CODES = ERROR_CODES | {
    "INVALID_STATE_TRANSITION", "RESOURCE_LOCK_CONFLICT", "INTERNAL_ERROR",
    "SESSION_NOT_ACTIVE", "SESSION_STORE_UNAVAILABLE", "BOOKING_CONFLICT",
    "RESOURCE_VERSION_CONFLICT", "IDEMPOTENCY_KEY_REUSE", "AI_PROVIDER_UNAVAILABLE",
}


def validate_payload(payload: object, *, allowed_errors=ERROR_CODES) -> dict:
    """MCP Tool의 공통 성공·실패 응답 구조와 Metadata를 검증"""

    if not isinstance(payload, dict):
        raise ValueError("Invalid MCP response")

    tool_name = payload.get("toolName")
    trace_id = payload.get("traceId")

    # 1. 성공 및 실패 공통 메타데이터 검증
    if (
        not isinstance(tool_name, str)
        or not tool_name.strip()
        or len(tool_name) > 100
        or not isinstance(trace_id, str)
        or not trace_id.strip()
        or len(trace_id) > 128
    ):
        raise ValueError("Invalid MCP response metadata")

    # 2. 성공 응답 검증
    if payload.get("ok") is True:
        if not isinstance(payload.get("data"), dict):
            raise ValueError("Invalid MCP success response")

        return payload

    # 3. 실패 응답 검증
    error = payload.get("error")

    if (
        payload.get("ok") is not False
        or not isinstance(error, dict)
        or not isinstance(error.get("code"), str)
        or error["code"] not in allowed_errors
        or type(error.get("retryable")) is not bool
    ):
        raise ValueError("Invalid MCP error response")

    # Contract에서 허용한 오류 정보만 반환
    return {
        "ok": False,
        "error": {
            "code": error["code"],
            "retryable": error["retryable"],
        },
        "toolName": tool_name,
        "traceId": trace_id,
    }


# 요청 Header의 조직·단지 정보 검증
def _get_request_scope(
    headers: dict,
) -> tuple[int, int | None]:
    """인증된 MCP 요청 Header에서 조직·단지 범위를 추출."""

    normalized = {
        key.lower(): value
        for key, value in headers.items()
    }

    organization_id = int(
        normalized["x-organization-id"]
    )

    complex_value = normalized.get("x-complex-id")

    complex_id = (
        int(complex_value)
        if complex_value is not None
        else None
    )

    if (
        organization_id <= 0
        or (
            complex_id is not None
            and complex_id <= 0
        )
    ):
        raise ValueError("Invalid MCP request scope")

    return organization_id, complex_id


async def invoke_tool(
    name: str,
    arguments: dict,
    *,
    headers: dict,
) -> dict:
    """MCP 호출에 대한 Span을 생성하고 Trace Context를 전달"""

    with operation_span("mcp.invoke", kind=SpanKind.CLIENT):
        return await _invoke_tool(
            name,
            arguments,
            headers=trace_headers(headers),
        )


async def _invoke_tool(
    name: str,
    arguments: dict,
    *,
    headers: dict,
) -> dict:
    """MCP Server에 비동기 Tool 호출을 수행하고 응답 Contract를 검증"""

    # 허용되지 않은 Tool은 설정 초기화 및 외부 통신 전에 차단
    if (
        name not in ALLOWED_INVENTORY_TOOLS
        and name not in ALLOWED_ASSET_TOOLS
        and name not in ALLOWED_WORKORDER_TOOLS
        and name not in ALLOWED_BOOKING_TOOLS
    ):
        raise HTTPException(
            status_code=403,
            detail="MCP tool not allowed",
        )

    settings = get_settings()

    try:
        # 1. 허용된 Tool 및 입력값 검증
        if name in ALLOWED_INVENTORY_TOOLS:
            validate_inventory_arguments(name, arguments)

        elif name in ALLOWED_ASSET_TOOLS:
            validate_asset_arguments(name, arguments)
        elif name in ALLOWED_WORKORDER_TOOLS:
            validate_workorder_arguments(name, arguments)
        else:
            validate_booking_arguments(name, arguments)

        # 인증된 MCP 요청의 조직·단지 범위 검증
        organization_id, complex_id = _get_request_scope(headers)

        # 2. MCP Server 연결 대상 검증
        url = urlsplit(settings.mcp_server_url)

        if (
            (url.scheme, url.hostname, url.port)
            not in ALLOWED_MCP_ORIGINS
            or url.username is not None
            or url.password is not None
            or url.query
            or url.fragment
            or url.path != "/mcp"
        ):
            raise ValueError("Invalid MCP Server URL")

        # MCP Client 연결 및 Tool 호출 과정에 전체 Timeout 적용
        async with asyncio.timeout(settings.mcp_timeout_seconds):

            # 인증 정보와 Trace Context를 포함하는 HTTP Client 생성
            async with httpx2.AsyncClient(
                headers=headers,
                timeout=httpx2.Timeout(settings.mcp_http_timeout_seconds),
                follow_redirects=False,
                trust_env=False,
            ) as http_client:

                # Streamable HTTP 방식으로 MCP Server에 연결
                async with Client(
                    streamable_http_client(
                        settings.mcp_server_url,
                        http_client=http_client,
                    )
                ) as client:
                    response = await client.call_tool(
                        name,
                        arguments=arguments,
                    )

        # 3. MCP 응답 데이터 추출
        # 구조화된 응답인 structured_content를 우선 사용
        payload = response.structured_content

        if payload is None:

            # 구조화된 응답이 없으면 Text Content에서 JSON 데이터 추출
            raw_text = "".join(
                item.text
                for item in response.content
                if getattr(item, "type", None) == "text"
            )

            # MCP SDK의 ToolError 메시지 접두어 제거
            if response.is_error:
                prefix = f"Error executing tool {name}: "

                raw_text = raw_text.removeprefix(prefix)

            payload = json.loads(raw_text)

        # 4. 공통 응답 구조 검증
        payload = validate_payload(
            payload, allowed_errors=(BOOKING_ERROR_CODES if name in ALLOWED_BOOKING_TOOLS else ERROR_CODES),
        )

        # 5. 요청한 Tool과 응답 Tool 일치 여부 확인
        if payload["toolName"] != name:
            raise ValueError("Mismatched MCP tool")

        # 6. MCP 오류 상태와 응답 본문 일치 여부 확인
        if response.is_error != (payload["ok"] is False):
            raise ValueError("Inconsistent MCP response status")

        # 7. 업무 서비스별 응답 Contract 검증
        if name in ALLOWED_INVENTORY_TOOLS:
            return validate_inventory_response(
                name,
                arguments,
                payload,
            )

        if name in ALLOWED_WORKORDER_TOOLS:
            return validate_workorder_response(name, arguments, payload,
                organization_id=organization_id, complex_id=complex_id)
        if name in ALLOWED_BOOKING_TOOLS:
            return validate_booking_response(name, arguments, payload,
                organization_id=organization_id, complex_id=complex_id)

        return validate_asset_response(
            name,
            arguments,
            payload,
            organization_id=organization_id,
            complex_id=complex_id,
        )

    except (TimeoutError, httpx2.TimeoutException) as exc:

        # MCP 통신 중 Timeout 발생 시 상세 정보 없이 Tool 이름만 기록
        logger.warning(
            "MCP invocation timed out: tool=%s",
            name,
        )

        raise HTTPException(
            status_code=504,
            detail="MCP request timed out",
        ) from exc

    except Exception as exc:

        # 인증 정보 및 외부 응답이 노출되지 않도록 Exception 유형만 기록
        logger.warning(
            "MCP invocation failed: %s (%s)",
            name,
            type(exc).__name__,
        )

        raise HTTPException(
            status_code=503,
            detail="MCP data could not be verified",
        ) from exc
