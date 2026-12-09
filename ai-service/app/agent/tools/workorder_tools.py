"""Request-scoped WorkOrder tools with independent live authorization."""
import json
import re
from datetime import datetime
from typing import Literal

from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field

from app.api.dependencies.authorization import authorize_workorder_my_read, authorize_workorder_admin_read
from app.conversations.access import collect_workorder_dependencies
from app.core.config import get_settings
from app.integrations.mcp_client import invoke_tool, validate_payload
from app.integrations.workorder_authorization import authorize_workorder_items, MAX_ID

Status = Literal["REPORTED", "ASSIGNED", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED"]
Priority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]
_NAMES = ("get_work_order", "search_work_orders", "get_my_work_orders")
_FIELDS = ("id", "organizationId", "complexId", "locationId", "assetId", "title",
           "status", "priority", "createdAt", "updatedAt")


def _positive(value):
    return type(value) is int and 0 < value <= MAX_ID


def _timestamp(value):
    return (isinstance(value, str) and len(value) <= 40
            and datetime.fromisoformat(value.replace("Z", "+00:00")).tzinfo is not None)


def validate_workorder_result(name, arguments, payload, organization_id, complex_id):
    """Validate the MCP envelope; project only explicitly allowed fields."""
    def row(value):
        if not isinstance(value, dict) or not all(k in value for k in _FIELDS):
            raise ValueError()
        if (not all(_positive(value[k]) for k in ("id", "organizationId", "locationId"))
                or value["organizationId"] != organization_id
                or value["complexId"] != complex_id
                or (value["complexId"] is not None and not _positive(value["complexId"]))
                or (value["assetId"] is not None and not _positive(value["assetId"]))
                or not isinstance(value["title"], str) or not value["title"].strip()
                or len(value["title"]) > 200
                or value["status"] not in ("REPORTED", "ASSIGNED", "IN_PROGRESS", "COMPLETED", "REJECTED", "CANCELLED")
                or value["priority"] not in ("LOW", "MEDIUM", "HIGH", "URGENT")
                or not all(_timestamp(value[k]) for k in ("createdAt", "updatedAt"))):
            raise ValueError()
        return {k: value[k] for k in _FIELDS}

    try:
        if not _positive(organization_id) or (complex_id is not None and not _positive(complex_id)):
            raise ValueError()
        meta = payload["meta"]
        if (name not in _NAMES or payload["ok"] is not True
                or meta["sourceService"] != "workorder"
                or meta["visibility"] != ("complex" if complex_id is not None else "organization")
                or not _timestamp(meta["checkedAt"])):
            raise ValueError()
        clean_meta = {k: meta[k] for k in ("sourceService", "visibility", "checkedAt")}
        if name == "get_work_order":
            data = row(payload["data"])
            if data["id"] != arguments["workOrderId"] or meta["resourceId"] != str(data["id"]):
                raise ValueError()
            ids = [data["id"]]
            clean_meta["resourceId"] = str(data["id"])
        else:
            raw = payload["data"]
            if type(arguments.get("limit")) is not int or not 1 <= arguments["limit"] <= 50:
                raise ValueError()
            items = raw["items"]
            if (not isinstance(items, list) or len(items) > arguments["limit"]
                    or type(raw["count"]) is not int or raw["count"] != len(items)
                    or type(raw["truncated"]) is not bool
                    or (raw["truncated"] and len(items) != arguments["limit"])):
                raise ValueError()
            items = [row(item) for item in items]
            ids = [item["id"] for item in items]
            if len(ids) != len(set(ids)) or meta["resourceIds"] != [str(i) for i in ids]:
                raise ValueError()
            for item in items:
                if any(arguments.get(k) is not None and item[k] != arguments[k]
                       for k in ("status", "priority", "assetId")):
                    raise ValueError()
            data = {"items": items, "count": len(items), "truncated": raw["truncated"]}
            clean_meta["resourceIds"] = [str(i) for i in ids]
        return {"ok": True, "data": data, "meta": clean_meta}, ids
    except (ValueError, KeyError, TypeError, AttributeError, OverflowError):
        raise HTTPException(503, "Invalid WorkOrder MCP result") from None


def create_workorder_tools(*, user, complex_id, access_token, sources):
    """Expose only role-specific read tools and retain private dependencies."""
    settings = get_settings()
    if not settings.mcp_tools_enabled or user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        return []
    if not isinstance(access_token, str) or not re.fullmatch(r"[A-Za-z0-9._~+/=-]+", access_token):
        raise HTTPException(401, "Authentication required")
    if (not _positive(user.member_id) or not _positive(user.organization_id)
            or (complex_id is not None and not _positive(complex_id))):
        raise HTTPException(422, "Invalid WorkOrder scope")
    if (not isinstance(settings.mcp_service_key, str)
            or len(settings.mcp_service_key.encode("utf-8")) < 43
            or settings.mcp_service_key.startswith("REPLACE_")):
        raise HTTPException(503, "WorkOrder MCP auth unavailable")
    headers = {"Authorization": "Bearer " + access_token,
               "X-FixOps-MCP-Key": settings.mcp_service_key,
               "X-Organization-Id": str(user.organization_id)}
    if complex_id is not None:
        headers["X-Complex-Id"] = str(complex_id)
    scope = dict(user=user, complex_id=complex_id, access_token=access_token)

    async def invoke(name, args):
        if name == "search_work_orders" and user.role == "ADMIN":
            await authorize_workorder_admin_read(**scope)
        elif name == "get_my_work_orders" and user.role == "TECHNICIAN":
            # No work IDs exist yet. Member scope + downstream /my authorization;
            # returned IDs must independently pass the resource-specific check.
            await authorize_workorder_my_read(**scope)
        elif name == "get_work_order":
            await authorize_workorder_items(**scope, work_order_ids=[args["workOrderId"]])
        else:
            raise HTTPException(403, "WorkOrder access denied")
        try:
            payload = validate_payload(await invoke_tool(name, args, headers=headers))
        except (ValueError, TypeError, KeyError):
            raise HTTPException(503, "Invalid WorkOrder MCP result") from None
        if payload["ok"] is False:
            code = payload["error"]["code"]
            if code in ("UNAUTHENTICATED", "ORG_ACCESS_DENIED", "RESOURCE_NOT_FOUND"):
                # Do not disclose existence through distinguishable item errors.
                raise HTTPException(403, "WorkOrder access denied")
            if code in ("DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"):
                raise HTTPException(503, "WorkOrder unavailable")
            raise HTTPException(422, "Invalid WorkOrder request")
        result, ids = validate_workorder_result(name, args, payload, user.organization_id, complex_id)
        markers = []
        if name == "search_work_orders":
            await authorize_workorder_admin_read(**scope)
            markers.append({"kind": "workorder_read"})
        elif name == "get_my_work_orders":
            await authorize_workorder_my_read(**scope)
            markers.append({"kind": "workorder_my_read"})
        if ids:
            await authorize_workorder_items(**scope, work_order_ids=ids)
            markers.append({"kind": "workorder_item_read", "work_order_ids": ids})
        # No await between validation and mutation; preserve accumulated dependencies.
        pending = list(sources)
        for marker in markers:
            if marker not in pending:
                pending.append(marker)
        try:
            collect_workorder_dependencies(pending)
        except ValueError:
            raise HTTPException(503, "WorkOrder dependency limit exceeded") from None
        sources[:] = pending
        return json.dumps(result, ensure_ascii=False)

    @tool("get_work_order")
    async def get_work_order(workOrderId: int = Field(gt=0, le=MAX_ID, strict=True)) -> str:
        """현재 업무 범위에서 접근 가능한 작업지시 한 건을 조회한다."""
        return await invoke("get_work_order", {"workOrderId": workOrderId})

    def filters(title, status, priority, assetId, limit):
        return {k: v for k, v in dict(title=title, status=status, priority=priority,
                                     assetId=assetId, limit=limit).items() if v is not None}

    @tool("search_work_orders")
    async def search_work_orders(title: str = Field(default="", max_length=100),
                                 status: Status | None = None, priority: Priority | None = None,
                                 assetId: int | None = Field(default=None, gt=0, le=MAX_ID, strict=True),
                                 limit: int = Field(default=10, ge=1, le=50, strict=True)) -> str:
        """관리자 권한 범위 내 작업지시 목록을 조회한다."""
        return await invoke("search_work_orders", filters(title, status, priority, assetId, limit))

    @tool("get_my_work_orders")
    async def get_my_work_orders(title: str = Field(default="", max_length=100),
                                 status: Status | None = None, priority: Priority | None = None,
                                 assetId: int | None = Field(default=None, gt=0, le=MAX_ID, strict=True),
                                 limit: int = Field(default=10, ge=1, le=50, strict=True)) -> str:
        """기술자 본인에게 배정된 작업지시 목록을 조회한다."""
        return await invoke("get_my_work_orders", filters(title, status, priority, assetId, limit))

    tools = [get_work_order, search_work_orders if user.role == "ADMIN" else get_my_work_orders]
    if getattr(settings, "booking_tools_enabled", False):
        from app.agent.tools.booking_tools import create_booking_tools
        tools.extend(create_booking_tools(user=user, complex_id=complex_id, access_token=access_token, sources=sources))
    return tools
