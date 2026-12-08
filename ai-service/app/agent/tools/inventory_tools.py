"""검증된 채팅 요청의 인증·인가 정보를 기반으로 AI Agent의 Inventory MCP Tool을 생성한다.

읽기 전용 Tool만 제공하며, 인증 정보는 Closure를 통해 전달하여
LLM의 Tool Schema에 노출되지 않도록 한다.
"""
import asyncio
import json
import logging
from typing import Annotated

from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field

from app.core.config import get_settings
from app.schemas.mcp_source import McpSource
from app.schemas.auth import VerifiedUserContext
from app.integrations.mcp_client import invoke_tool
from app.integrations.inventory_response import ALLOWED_INVENTORY_TOOLS
from app.integrations.inventory_arguments import (
    PartStockArguments,
    LowStockArguments,
    SearchPartsArguments,
)


logger = logging.getLogger(__name__)


def create_inventory_tools(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    sources: list[dict] | None = None,
) -> list:
    """사용자의 Role과 접근 범위를 기반으로 Inventory MCP Tool 목록을 생성한다."""
    settings = get_settings()

    # MCP Tool 활성화 여부 및 사용자 Role 검증
    if not settings.mcp_tools_enabled or user.role not in ("ADMIN", "TECHNICIAN"):
        return []

    # MCP Service Key의 최소 길이 검증
    if len(settings.mcp_service_key.encode("utf-8")) < 43:
        raise HTTPException(status_code=503, detail="Inventory MCP auth unavailable")

    # 검증된 사용자 인증 정보와 조직 범위를 HTTP Header에 설정
    headers = {
        "Authorization": f"Bearer {access_token}",
        "X-FixOps-MCP-Key": settings.mcp_service_key,
        "X-Organization-Id": str(user.organization_id),
    }
    if complex_id is not None:
        headers["X-Complex-Id"] = str(complex_id)

    # 검증된 채팅 요청 단위로 성공한 Tool 실행 결과를 Cache에 저장
    # 서로 다른 사용자 또는 대화 차례 간에는 Cache를 공유하지 않음
    successful_results: dict[tuple[str, str], str] = {}

    # 동일한 Tool과 arguments에 대한 중복 동시 호출을 방지하는 Lock
    locks: dict[tuple[str, str], asyncio.Lock] = {}

    async def invoke(name: str, arguments: dict) -> str:
        """Tool 호출 결과의 Cache를 관리하고 성공한 응답의 MCP Source를 수집한다."""

        # Tool 이름과 정렬된 arguments를 조합하여 Cache Key 생성
        key = (
            name,
            json.dumps(
                arguments,
                sort_keys=True,
                ensure_ascii=False,
            ),
        )

        # 동일한 Cache Key에 대한 동시 호출을 순차적으로 처리
        async with locks.setdefault(key, asyncio.Lock()):

            # 이전에 성공한 동일 요청의 결과가 존재하면 재사용
            if key in successful_results:
                logger.info("[Inventory MCP] reused request-local result: %s", name)
                return successful_results[key]

            # MCP Tool을 호출하고 응답을 JSON 문자열로 변환
            payload = await fetch(name, arguments)
            result = json.dumps(payload, ensure_ascii=False)

            # 성공한 응답만 Source 수집 및 Cache 저장 대상으로 사용
            if payload["ok"] is True:
                if sources is not None:

                    data = payload["data"]

                    # Inventory 조회 결과의 출처 및 조회 시각 정보 생성
                    source = McpSource(
                        kind="mcp",
                        source_service=data["sourceService"],
                        resource_id=data["resourceId"],
                        checked_at=data["checkedAt"],
                        tool_name=name,
                        visibility=data["visibility"],
                    ).model_dump(mode="json")

                    # 동일한 MCP Source의 중복 등록 방지
                    if source not in sources:
                        sources.append(source)

                successful_results[key] = result

            return result

    async def fetch(name: str, arguments: dict) -> dict:
        """허용된 MCP Tool을 호출하고 실패 응답의 오류 코드를 HTTPException으로 변환하거나 반환한다."""

        # 허용 목록에 포함되지 않은 Inventory Tool 호출 방지
        if name not in ALLOWED_INVENTORY_TOOLS:
            raise RuntimeError("Inventory MCP tool is not allowed")

        payload = await invoke_tool(
            name,
            arguments,
            headers=headers,
        )

        # 정상적인 MCP 응답 반환
        if payload["ok"] is True:
            return payload

        code = payload["error"]["code"]

        # 민감한 응답 내용 대신 Tool 이름과 오류 코드만 로그에 기록
        logger.warning(
            "[Inventory MCP] tool=%s, code=%s",
            name,
            code,
        )

        # 업무 서비스의 인증·인가 실패
        if code in (
            "UNAUTHENTICATED",
            "ORG_ACCESS_DENIED",
        ):
            raise HTTPException(
                status_code=403,
                detail="Inventory access denied",
            )

        # 호출 제한
        if code == "RATE_LIMITED":
            raise HTTPException(
                status_code=429,
                detail="Inventory rate limit exceeded",
            )

        # 의존 서비스 장애
        if code == "DEPENDENCY_UNAVAILABLE":
            raise HTTPException(
                status_code=503,
                detail="Inventory service unavailable",
            )

        # 의존 서비스 응답 시간 초과
        if code == "DEPENDENCY_TIMEOUT":
            raise HTTPException(
                status_code=504,
                detail="Inventory request timeout",
            )

        # INVALID_INPUT, RESOURCE_NOT_FOUND는 서버 장애와 구분
        # Agent가 실패 원인을 판단할 수 있도록 MCP 응답을 그대로 반환
        return payload

    @tool("get_part_stock", args_schema=PartStockArguments)
    async def get_part_stock(partId: int = Field(ge=1)) -> str:
        """부품 ID(partId)를 기준으로 현재 재고 수량 및 안전재고를 조회"""

        return await invoke("get_part_stock", {"partId": partId})

    @tool("get_low_stock_parts", args_schema=LowStockArguments)
    async def get_low_stock_parts(limit: Annotated[int, Field(ge=1, le=50)] = 10) -> str:
        """현재 재고 수량이 안전재고보다 적은 부품 목록을 최대 limit개 조회"""

        return await invoke("get_low_stock_parts", {"limit": limit})

    @tool("search_parts", args_schema=SearchPartsArguments)
    async def search_parts(
        query: Annotated[str | None, Field(min_length=1, max_length=100)] = None,
        limit: Annotated[int, Field(ge=1, le=50)] = 10,
    ) -> str:
        """활성 상태(ACTIVE)의 부품 목록과 현재 조직의 재고를 조회한다.

        전체 부품 목록을 조회할 때는 query를 생략하고,
        특정 부품 이름 또는 SKU를 검색할 때는 query를 전달한다.
        최대 limit개의 검색 결과를 반환한다.
        """

        arguments = {"limit": limit}

        if query is not None:

            # 공백으로만 구성된 검색어는 유효하지 않은 입력으로 처리
            if not query.strip():
                return json.dumps({"ok": False, "error": {"code": "INVALID_INPUT", "retryable": False}})

            arguments["query"] = query.strip()

        return await invoke("search_parts", arguments)

    # AI Agent에서 사용할 읽기 전용 Inventory Tool 목록 반환
    return [get_part_stock, get_low_stock_parts, search_parts]
