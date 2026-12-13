"""업무 서비스 MCP Tool의 공통 실행 및 응답 처리를 담당."""

import re
import asyncio
import json
import logging
from collections.abc import Awaitable, Callable

from fastapi import HTTPException

from app.core.exceptions import LookupUnavailable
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

    if (
        not isinstance(service_key, str)
        or service_key.startswith("REPLACE_")
        or len(service_key.encode("utf-8")) < 43
    ):
        raise HTTPException(
            status_code=503,
            detail="MCP auth unavailable",
        )

    if (
        not isinstance(access_token, str)
        or not re.fullmatch(
            r"[A-Za-z0-9._~+/=-]+",
            access_token,
        )
    ):
        raise HTTPException(
            status_code=401,
            detail="Authentication required",
        )

    if (
        type(user.organization_id) is not int
        or not 0 < user.organization_id <= 2**63 - 1
        or (
            complex_id is not None
            and (
                type(complex_id) is not int
                or not 0 < complex_id <= 2**63 - 1
            )
        )
    ):
        raise HTTPException(
            status_code=422,
            detail="Invalid MCP scope",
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
        authorize_read: Callable[[], Awaitable[None]] | None = None,
        sources: list[dict] | None = None,
        authorize_dependencies: Callable[[list[dict]], Awaitable[None]] | None = None,
    ):
        self.source_service = source_service
        self.allowed_tools = allowed_tools
        self.headers = dict(headers)
        self.invoke_tool = invoke_tool
        self.authorize_read = authorize_read
        self.authorize_dependencies = authorize_dependencies
        self.sources = sources

        if source_service == "workorder":
            if authorize_dependencies is None or sources is None:
                raise ValueError("WorkOrder requires live authorization and sources")
        elif authorize_read is None:
            raise ValueError("MCP requires live authorization")

        self.successful_results: dict[
            tuple[str, str], str
        ] = {}

        self.locks: dict[
            tuple[str, str], asyncio.Lock
        ] = {}


    async def invoke(
        self,
        name: str,
        arguments: dict,
    ) -> str:
        """업무 조회 권한을 검증하고 MCP Tool 실행 결과를 관리."""

        if name not in self.allowed_tools:
            raise RuntimeError("MCP tool is not allowed")

        key = (
            name,
            json.dumps(
                arguments,
                sort_keys=True,
                ensure_ascii=False,
            ),
        )

        async with self.locks.setdefault(
            key,
            asyncio.Lock(),
        ):
            # MCP 호출 및 기존 결과 재사용 전 현재 접근 권한 검증
            try:
                await self._authorize(name, arguments)
            except HTTPException as exc:
                # 신규 개별 대상의 거부만 대화 안내 대상으로 분류한다.
                # 캐시 및 조회 이후 권한 철회는 기존 오류 경로를 유지한다.
                if (
                    self.source_service == "workorder"
                    and name in ("get_work_order", "get_available_slots")
                    and key not in self.successful_results
                    and exc.status_code == 403
                ):
                    logger.warning(
                        "[workorder MCP] initial resource check denied: tool=%s",
                        name,
                    )
                    raise LookupUnavailable(403, tool_name=name) from exc
                raise

            if key in self.successful_results:
                if self.source_service == "workorder":
                    cached = json.loads(self.successful_results[key])
                    await self._authorize(name, arguments, cached["data"])
                logger.info(
                    "[%s MCP] reused request-local result: %s",
                    self.source_service,
                    name,
                )

                return self.successful_results[key]

            payload = await self._fetch(name, arguments)
            result = json.dumps(payload, ensure_ascii=False)

            if payload["ok"] is True:

                # 조회 중 권한이 철회되었는지 재검증
                await self._authorize(name, arguments, payload["data"])

                self._collect_source(
                    name,
                    payload["data"],
                )

                self.successful_results[key] = result

            return result

    @staticmethod
    def _workorder_dependencies(name: str, arguments: dict, data: dict | None = None) -> list[dict]:
        """조회 전에는 요청 범위, 조회 후에는 반환된 모든 작업지시를 검증."""
        if name == "get_available_slots":
            return [{"kind": "booking_availability_read", "work_order_ids": [arguments["workOrderId"]]}]
        if name == "get_work_order":
            return [{"kind": "workorder_item_read", "work_order_ids": [arguments["workOrderId"]]}]
        if name not in ("search_work_orders", "get_my_work_orders"):
            raise ValueError("Unsupported WorkOrder tool")
        dependencies = [{"kind": "workorder_read" if name == "search_work_orders" else "workorder_my_read"}]
        if data is not None and data["resourceIds"]:
            dependencies.append({
                "kind": "workorder_item_read",
                "work_order_ids": [int(value) for value in data["resourceIds"]],
            })
        return dependencies

    async def _authorize(self, name: str, arguments: dict, data: dict | None = None) -> None:
        if self.source_service == "workorder":
            await self.authorize_dependencies(self._workorder_dependencies(name, arguments, data))
        else:
            await self.authorize_read()

    def _collect_source(
        self,
        name: str,
        data: dict,
    ) -> None:
        """조회 출처 및 내부 업무 접근 권한 의존성을 수집."""

        if self.sources is None:
            return

        source = McpSource(
            kind="mcp",
            source_service=data["sourceService"],
            resource_id=data["resourceId"],
            checked_at=data["checkedAt"],
            tool_name=name,
            visibility=data["visibility"],
            **({"resource_ids": [int(value) for value in data["resourceIds"]]}
               if name in ("search_work_orders", "get_my_work_orders") else {}),
        ).model_dump(mode="json")

        if source["source_service"] != self.source_service:
            raise ValueError("Mismatched MCP source service")

        if self.source_service == "workorder":
            arguments = ({"workOrderId": int(data["resourceId"].split(":", 1)[1])}
                         if name in ("get_work_order", "get_available_slots") else {})
            for item in [source, *self._workorder_dependencies(name, arguments, data)]:
                if item not in self.sources:
                    self.sources.append(item)
            return

        # 업무별 내부 접근 권한 의존성
        dependency_kinds = {
            "inventory": "inventory_read",
            "asset": "asset_read",
        }

        dependency_kind = dependency_kinds.get(
            self.source_service
        )

        if dependency_kind is None:
            raise ValueError("Unsupported MCP source service")

        dependency = {
            "kind": dependency_kind,
        }

        if source not in self.sources:
            self.sources.append(source)

        if dependency not in self.sources:
            self.sources.append(dependency)

    async def _fetch(
        self,
        name: str,
        arguments: dict,
    ) -> dict:
        """MCP Tool을 호출하고 실패 응답을 처리."""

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

        if code == "RESOURCE_NOT_FOUND":
            raise LookupUnavailable(404, tool_name=name)

        if code == "INVALID_INPUT":
            raise LookupUnavailable(422, tool_name=name)

        if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED", "SESSION_NOT_ACTIVE"):
            raise HTTPException(
                status_code=403,
                detail=f"{service} access denied",
            )

        if code == "RATE_LIMITED":
            raise HTTPException(
                status_code=429,
                detail=f"{service} rate limit exceeded",
            )

        if code in ("DEPENDENCY_UNAVAILABLE", "SESSION_STORE_UNAVAILABLE", "INTERNAL_ERROR", "AI_PROVIDER_UNAVAILABLE"):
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
