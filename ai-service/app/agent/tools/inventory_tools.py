"""Request-scoped Inventory MCP tools for the AI Agent.

Only read-only inventory tools are exposed. Credentials never enter the LLM
tool schema: the closure binds the verified chat request's auth context.
"""
import json
from datetime import datetime

from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field

from app.core.config import get_settings
from app.api.dependencies.authorization import authorize_inventory_read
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
    sources: list[dict] | None = None,
) -> list:
    """Bind request identity outside model-supplied tool arguments."""
    settings = get_settings()
    if not settings.mcp_tools_enabled or user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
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
        if name not in ALLOWED_INVENTORY_TOOLS:
            raise RuntimeError("Inventory MCP tool is not allowed")
        await authorize_inventory_read(user=user, complex_id=complex_id, access_token=access_token)
        payload = await invoke_tool(name, arguments, headers=headers)
        if payload["ok"] is False:
            code = payload["error"]["code"]
            if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED"):
                raise HTTPException(status_code=403, detail="Inventory access denied")
            if code in ("DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"):
                raise HTTPException(status_code=503, detail=payload["error"])
        if payload["ok"] is True:
            payload = validate_inventory_result(name, arguments, payload)
            await authorize_inventory_read(user=user, complex_id=complex_id, access_token=access_token)
            if sources is not None:
                dependency = {"kind": "inventory_read"}
                if dependency not in sources:
                    sources.append(dependency)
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


def validate_inventory_result(name: str, arguments: dict, payload: dict) -> dict:
    """Validate the MCP boundary independently and project only documented fields."""
    def integer(value, minimum=0):
        return type(value) is int and minimum <= value <= 2**63 - 1

    def item(value, fields):
        if not isinstance(value, dict) or not integer(value.get("partId"), 1):
            raise ValueError("invalid part")
        for key in fields:
            v = value.get(key)
            if key in ("quantity", "safetyStock"):
                if not integer(v):
                    raise ValueError("invalid quantity")
            elif key == "status":
                if v not in ("ACTIVE", "INACTIVE"):
                    raise ValueError("invalid status")
            elif key == "belowSafetyStock":
                if type(v) is not bool:
                    raise ValueError("invalid stock flag")
            elif not isinstance(v, str) or len(v) > 200:
                raise ValueError("invalid text")
        return {key: value[key] for key in ("partId", *fields)}

    try:
        data, meta = payload["data"], payload["meta"]
        if meta.get("sourceService") != "inventory" or meta.get("visibility") != "ORG":
            raise ValueError("invalid source")
        timestamp = meta["checkedAt"]
        if not isinstance(timestamp, str) or len(timestamp) > 40 or datetime.fromisoformat(timestamp.replace("Z", "+00:00")).tzinfo is None:
            raise ValueError("invalid timestamp")
        if name == "get_part_stock":
            fields = ("sku", "name", "quantity", "unit", "safetyStock", "status", "belowSafetyStock")
            result = item(data, fields)
            if (result["partId"] != arguments["partId"]
                    or meta.get("resourceId") != f"part:{arguments['partId']}"
                    or result["belowSafetyStock"] != (result["quantity"] < result["safetyStock"])):
                raise ValueError("invalid detail")
            if "truncated" in data:
                if type(data["truncated"]) is not bool:
                    raise ValueError("invalid truncation")
                result["truncated"] = data["truncated"]
        elif name in ("search_parts", "get_low_stock_parts"):
            fields = ("sku", "name", "quantity", "unit", "status") if name == "search_parts" else ("sku", "name", "quantity", "unit", "safetyStock")
            rows = data["items"]
            if (not isinstance(rows, list) or len(rows) > min(arguments["limit"], 50)
                    or not integer(data["count"]) or data["count"] != len(rows)
                    or type(data["truncated"]) is not bool or meta.get("resourceId") != "part:list"):
                raise ValueError("invalid page")
            items = [item(row, fields) for row in rows]
            if len({row["partId"] for row in items}) != len(items):
                raise ValueError("duplicate part")
            if name == "search_parts" and any(row["status"] != "ACTIVE" for row in items):
                raise ValueError("inactive part")
            if name == "get_low_stock_parts" and any(row["quantity"] >= row["safetyStock"] for row in items):
                raise ValueError("invalid low stock")
            result = {"items": items, "count": len(items), "truncated": data["truncated"]}
        else:
            raise ValueError("invalid tool")
        return {"ok": True, "data": result, "meta": {key: meta[key] for key in
                ("sourceService", "resourceId", "checkedAt", "visibility")}}
    except (KeyError, TypeError, ValueError, AttributeError, OverflowError):
        raise HTTPException(status_code=503, detail="Invalid Inventory MCP result")
