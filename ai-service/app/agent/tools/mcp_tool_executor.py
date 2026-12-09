"""업무 서비스 MCP Tool의 공통 실행 및 응답 처리를 담당."""

import asyncio
import json
import logging
from collections.abc import Awaitable, Callable

from fastapi import HTTPException

from app.schemas.mcp_source import McpSource
from app.schemas.auth import VerifiedUserContext


logger = logging.getLogger(__name__)


def build_mcp_headers(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    service_key: str,
) -> dict[str, str]:
    """검증된 사용자 인증 및 접근 범위의 MCP Header를 생성."""

    if len(service_key.encode("utf-8")) < 43:
        raise HTTPException(
            status_code=503,
            detail="MCP auth unavailable",
        )

    headers = {
        "Authorization": f"Bearer {access_token}",
        "X-FixOps-MCP-Key": service_key,
        "X-Organization-Id": str(user.organization_id),
    }

    if complex_id is not None:
        headers["X-Complex-Id"] = str(complex_id)

    return headers


class McpToolExecutor:
    """채팅 요청 단위로 MCP Tool 호출 및 조회 결과를 관리."""

    def __init__(
        self,
        *,
        source_service: str,
        allowed_tools: frozenset[str],
        headers: dict[str, str],
        invoke_tool: Callable[..., Awaitable[dict]],
        sources: list[dict] | None = None,
    ):
        self.source_service = source_service
        self.allowed_tools = allowed_tools
        self.headers = dict(headers)
        self.invoke_tool = invoke_tool
        self.sources = sources

        self.successful_results: dict[tuple[str, str], str] = {}
        self.locks: dict[tuple[str, str], asyncio.Lock] = {}

    async def invoke(
        self,
        name: str,
        arguments: dict,
    ) -> str:
        """MCP Tool을 호출하고 성공한 결과와 Source를 관리."""

        key = (
            name,
            json.dumps(
                arguments,
                sort_keys=True,
                ensure_ascii=False,
            ),
        )

        async with self.locks.setdefault(key, asyncio.Lock()):

            if key in self.successful_results:
                logger.info(
                    "[%s MCP] reused request-local result: %s",
                    self.source_service,
                    name,
                )
                return self.successful_results[key]

            payload = await self._fetch(name, arguments)
            result = json.dumps(payload, ensure_ascii=False)

            if payload["ok"] is True:
                self._collect_source(name, payload["data"])
                self.successful_results[key] = result

            return result

    def _collect_source(
        self,
        name: str,
        data: dict,
    ) -> None:
        """검증된 MCP 응답의 Source를 수집."""

        if self.sources is None:
            return

        source = McpSource(
            kind="mcp",
            source_service=data["sourceService"],
            resource_id=data["resourceId"],
            checked_at=data["checkedAt"],
            tool_name=name,
            visibility=data["visibility"],
        ).model_dump(mode="json")

        if source["source_service"] != self.source_service:
            raise ValueError("Mismatched MCP source service")

        if source not in self.sources:
            self.sources.append(source)

    async def _fetch(
        self,
        name: str,
        arguments: dict,
    ) -> dict:
        """MCP Tool을 호출하고 실패 응답을 처리."""

        if name not in self.allowed_tools:
            raise RuntimeError("MCP tool is not allowed")

        payload = await self.invoke_tool(
            name,
            arguments,
            headers=self.headers,
        )

        if payload["ok"] is True:
            return payload

        code = payload["error"]["code"]

        logger.warning(
            "[%s MCP] tool=%s, code=%s",
            self.source_service,
            name,
            code,
        )

        service = self.source_service.capitalize()

        if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED"):
            raise HTTPException(
                status_code=403,
                detail=f"{service} access denied",
            )

        if code == "RATE_LIMITED":
            raise HTTPException(
                status_code=429,
                detail=f"{service} rate limit exceeded",
            )

        if code == "DEPENDENCY_UNAVAILABLE":
            raise HTTPException(
                status_code=503,
                detail=f"{service} service unavailable",
            )

        if code == "DEPENDENCY_TIMEOUT":
            raise HTTPException(
                status_code=504,
                detail=f"{service} request timeout",
            )

        return payload
