"""검증된 채팅 요청의 인증·인가 정보를 기반으로 AI Agent의 Inventory MCP Tool을 생성한다.

읽기 전용 Tool만 제공하며, 인증 정보는 Closure를 통해 전달하여
LLM의 Tool Schema에 노출되지 않도록 한다.
"""
import json
from typing import Annotated

from langchain_core.tools import tool
from pydantic import Field

from app.core.config import get_settings
from app.api.dependencies.authorization import authorize_inventory_read
from app.schemas.auth import VerifiedUserContext
from app.integrations.mcp_client import invoke_tool
from app.integrations.inventory_response import ALLOWED_INVENTORY_TOOLS
from app.integrations.inventory_arguments import (
    PartStockArguments,
    LowStockArguments,
    SearchPartsArguments,
)
from app.agent.tools.mcp_tool_executor import (
    McpToolExecutor,
    build_mcp_headers,
)


def create_inventory_tools(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    sources: list[dict] | None = None,
) -> list:
    """사용자의 Role과 접근 범위를 기반으로 Inventory MCP Tool 목록을 생성한다."""
    settings = get_settings()
    if (
        not settings.mcp_tools_enabled
        or user.account_type != "PERSONAL"
        or user.role not in ("ADMIN", "TECHNICIAN")
    ):
        return []

    headers = build_mcp_headers(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        service_key=settings.mcp_service_key,
    )

    async def authorize_read() -> None:
        """현재 사용자의 Inventory 조회 권한을 검증."""

        await authorize_inventory_read(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )

    executor = McpToolExecutor(
        source_service="inventory",
        allowed_tools=ALLOWED_INVENTORY_TOOLS,
        headers=headers,
        invoke_tool=invoke_tool,
        authorize_read=authorize_read,
        sources=sources,
    )

    @tool("get_part_stock", args_schema=PartStockArguments)
    async def get_part_stock(partId: int = Field(ge=1)) -> str:
        """부품 ID(partId)를 기준으로 현재 재고 수량 및 안전재고를 조회"""

        return await executor.invoke("get_part_stock", {"partId": partId})

    @tool("get_low_stock_parts", args_schema=LowStockArguments)
    async def get_low_stock_parts(limit: Annotated[int, Field(ge=1, le=50)] = 10) -> str:
        """현재 재고 수량이 안전재고보다 적은 부품 목록을 최대 limit개 조회"""

        return await executor.invoke("get_low_stock_parts", {"limit": limit})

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

        return await executor.invoke("search_parts", arguments)

    # AI Agent에서 사용할 읽기 전용 Inventory Tool 목록 반환
    return [get_part_stock, get_low_stock_parts, search_parts]
