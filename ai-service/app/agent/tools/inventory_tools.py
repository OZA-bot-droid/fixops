"""Request-scoped Inventory MCP tools for the AI Agent.

Only read-only inventory tools are exposed. Credentials never enter the LLM
tool schema: the closure binds the verified chat request's auth context.
"""
import json

from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field

from app.core.config import get_settings
from app.schemas.auth import VerifiedUserContext

from app.integrations.mcp_client import invoke_tool
import logging

logger = logging.getLogger(__name__)
ALLOWED_INVENTORY_TOOLS = frozenset({
    "get_part_stock", "get_low_stock_parts", "search_parts",
})


def create_inventory_tools(
    *, user: VerifiedUserContext, complex_id: int | None,
    access_token: str,
) -> list:
    """Bind request identity outside model-supplied tool arguments."""
    settings = get_settings()
    if not settings.mcp_tools_enabled or user.role not in ("ADMIN", "TECHNICIAN"):
        return []
    if len(settings.mcp_service_key.encode("utf-8")) < 43:
        raise HTTPException(status_code=503, detail="Inventory MCP auth unavailable")
    headers = {
        "Authorization": f"Bearer {access_token}",
        "X-FixOps-MCP-Key": settings.mcp_service_key,
        "X-Organization-Id": str(user.organization_id),
    }
    if complex_id is not None:
        headers["X-Complex-Id"] = str(complex_id)

    async def invoke(name: str, arguments: dict) -> str:
        payload = await invoke_tool(
            name,
            arguments,
            headers=headers,
        )

        if payload["ok"] is False:
            code = payload["error"]["code"]

            # 추가
            logger.warning(
                "[Inventory MCP] tool=%s, code=%s",
                name,
                code,
            )

            if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED"):
                raise HTTPException(
                    status_code=403,
                    detail="Inventory access denied",
                )
        if name not in ALLOWED_INVENTORY_TOOLS:
            raise RuntimeError("Inventory MCP tool is not allowed")
        payload = await invoke_tool(name, arguments, headers=headers)
        if payload["ok"] is False:
            code = payload["error"]["code"]
            if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED"):
                raise HTTPException(status_code=403, detail="Inventory access denied")
            if code in ("DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"):
                raise HTTPException(status_code=503, detail=payload["error"])
        return json.dumps(payload, ensure_ascii=False)

    @tool("get_part_stock")
    async def get_part_stock(partId: int = Field(ge=1)) -> str:
        """부품 ID로 실제 재고 및 안전재고를 조회한다."""
        return await invoke("get_part_stock", {"partId": partId})

    @tool("get_low_stock_parts")
    async def get_low_stock_parts(limit: int = Field(default=10, ge=1, le=50)) -> str:
        """안전재고 미만 부품 목록을 조회한다."""
        return await invoke("get_low_stock_parts", {"limit": limit})

    @tool("search_parts")
    async def search_parts(
        query: str = Field(min_length=1, max_length=100),
        limit: int = Field(default=10, ge=1, le=50),
    ) -> str:
        """이름이나 SKU로 실제 부품 목록을 검색한다."""
        return await invoke("search_parts", {"query": query, "limit": limit})

    return [get_part_stock, get_low_stock_parts, search_parts]
