"""Read-only WorkOrder MCP tools. Authorization remains downstream."""
from datetime import datetime, timezone
import os
from uuid import uuid4
from typing import Annotated, Any, Literal
import httpx
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from mcp.server.mcpserver import Context
from app.core.config import get_settings
from app.core.mcp_result_adapter import adapt_tool_result
from app.schemas.tool_result import build_tool_success, build_tool_failure
from app.core.workorder_resource_labels import enrich_resource_labels
from app.core.delegation import DelegatedContext, parse_delegation

Status = Literal["REPORTED","ASSIGNED","IN_PROGRESS","COMPLETED","REJECTED","CANCELLED"]
Priority = Literal["LOW","MEDIUM","HIGH","URGENT"]

class DetailArguments(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")
    workOrderId: int = Field(gt=0, le=2**63-1)

class SearchArguments(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")
    title: str = Field(default="",max_length=100)
    status: Status | None = None
    priority: Priority | None = None
    assetId: int | None = Field(default=None,gt=0,le=2**63-1)
    limit: int = Field(default=10,ge=1,le=50)

class MyWorkOrdersArguments(SearchArguments):
    """Only search filters; identity and scope come from delegated context."""


class WorkOrderToolError(RuntimeError):
    pass

def _row(value, context):
    def positive(v):
        return type(v) is int and 0<v<=2**63-1
    if not isinstance(value,dict):
        raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
    if (not all(positive(value.get(k)) for k in ("id","organizationId","locationId"))
        or value["organizationId"]!=context.organization_id
        or "complexId" not in value or value.get("complexId")!=context.complex_id
        or (context.complex_id is not None and not positive(value.get("complexId")))
        or value.get("status") not in ("REPORTED","ASSIGNED","IN_PROGRESS","COMPLETED","REJECTED","CANCELLED")
        or value.get("priority") not in ("LOW","MEDIUM","HIGH","URGENT")
        or not isinstance(value.get("title"),str) or not value["title"].strip() or len(value["title"])>200):
        raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
    fields=("id","organizationId","locationId","title","status","priority","createdAt","updatedAt")
    result={k:value.get(k) for k in fields}
    result["complexId"]=context.complex_id
    for k in ("assetId",):
        v=value.get(k)
        if v is not None and not positive(v): raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        result[k]=v
    for k in ("createdAt","updatedAt"):
        v=result[k]
        try:
            if not isinstance(v,str) or len(v)>40 or datetime.fromisoformat(v.replace("Z","+00:00")).tzinfo is None: raise ValueError()
        except ValueError:
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE") from None
    for k in ("reportedByName", "assignedToName"):
        v = value.get(k)
        if v is not None and (not isinstance(v, str) or len(v) > 200):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        result[k] = v if v and v.strip() else None
    # Deliberately exclude reporter/assignee IDs, free-text descriptions,
    # related orders and booking details from the initial LLM projection.
    return result

class WorkOrderRestAdapter:
    def __init__(self,base_url=None,transport=None):
        self.base_url=(base_url or os.getenv("WORKORDER_SERVICE_URL","http://workorder:8083")).rstrip("/")
        self.transport=transport

    async def _get(self,path,context,params=None):
        try:
            url=httpx.URL(self.base_url)
            if (url.scheme not in ("http","https") or not url.host or url.userinfo
                or url.query or url.fragment or url.path not in ("","/")):
                raise ValueError("Invalid service origin")
            async with httpx.AsyncClient(timeout=5,follow_redirects=False,trust_env=False,transport=self.transport) as client:
                response=await client.get(self.base_url+path,params=params,headers=context.authorization_headers())
            if response.status_code in (401,403): raise WorkOrderToolError("ORG_ACCESS_DENIED")
            if response.status_code==404: raise WorkOrderToolError("RESOURCE_NOT_FOUND")
            if response.status_code!=200: raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
            payload=response.json()
            if not isinstance(payload,dict) or payload.get("success") is not True or not isinstance(payload.get("data"),dict):
                raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
            return payload["data"]
        except (httpx.HTTPError,httpx.InvalidURL,ValueError):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE") from None

    async def get_work_order(self,arguments:DetailArguments,context:DelegatedContext):
        # The detail endpoint authorizes against the stored resource and assignee.
        row=_row(await self._get(f"/work-orders/{arguments.workOrderId}",context),context)
        if row["id"]!=arguments.workOrderId: raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        return row

    async def search_work_orders(self,arguments:SearchArguments,context:DelegatedContext):
        # ADMIN-only downstream endpoint, never fall back to /my on denial.
        params={**context.scope_params(),"page":0,"size":arguments.limit}
        for key,value in arguments.model_dump(exclude_none=True,exclude={"limit"}).items():
            if value!="": params[key]=value
        data=await self._get("/work-orders",context,params)
        rows=data.get("content")
        if (not isinstance(rows,list) or len(rows)>arguments.limit
            or type(data.get("number")) is not int or data["number"]!=0
            or type(data.get("totalElements")) is not int or data["totalElements"]<len(rows)
            or len(rows)!=min(arguments.limit,data["totalElements"])):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        rows=[_row(row,context) for row in rows]
        if len({r["id"] for r in rows})!=len(rows): raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        for r in rows:
            if any(getattr(arguments,k) is not None and r[k]!=getattr(arguments,k) for k in ("status","priority","assetId")):
                raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        return {"items":rows,"count":len(rows),"truncated":data["totalElements"]>len(rows)}

    async def get_my_work_orders(self,arguments:MyWorkOrdersArguments,context:DelegatedContext):
        """TECHNICIAN-only downstream route; never substitute the admin list."""
        if not isinstance(arguments, MyWorkOrdersArguments):
            raise WorkOrderToolError("INVALID_INPUT")
        params={**context.scope_params(),"page":0,"size":arguments.limit}
        for key,value in arguments.model_dump(exclude_none=True,exclude={"limit"}).items():
            if value!="": params[key]=value
        data=await self._get("/work-orders/my",context,params)
        rows=data.get("content")
        if (not isinstance(rows,list) or len(rows)>arguments.limit
            or type(data.get("number")) is not int or data["number"]!=0
            or type(data.get("totalElements")) is not int or data["totalElements"]<len(rows)
            or len(rows)!=min(arguments.limit,data["totalElements"])):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        # The downstream role check and repository predicate bind assignedTo to
        # the authenticated member. DelegatedContext does not authenticate a
        # member ID; never infer it from unverified JWT claims or response rows.
        # Require a valid assignee in every row before projecting it away.
        if any(not isinstance(r,dict) or "complexId" not in r
               or type(r.get("assignedTo")) is not int
               or not 0<r["assignedTo"]<=2**63-1 for r in rows):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        if len({r["assignedTo"] for r in rows})>1:
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        items=[_row(r,context) for r in rows]
        if len({r["id"] for r in items})!=len(items):
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        for r in items:
            if any(getattr(arguments,k) is not None and r[k]!=getattr(arguments,k)
                   for k in ("status","priority","assetId")):
                raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        return {"items":items,"count":len(items),"truncated":data["totalElements"]>len(items)}


def _error(name, code, trace_id):
    if code not in ("INVALID_INPUT", "UNAUTHENTICATED", "ORG_ACCESS_DENIED",
                    "RESOURCE_NOT_FOUND", "DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"):
        code = "DEPENDENCY_UNAVAILABLE"
    return build_tool_failure(
        tool_name=name, code=code,
        retryable=code in ("DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"),
        trace_id=trace_id,
    ).model_dump(by_alias=True)


def _success(name, result, context, trace_id, limit=None):
    meta = {"sourceService": "workorder",
            "checkedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
            "visibility": "complex" if context.complex_id is not None else "organization"}
    if name == "get_work_order":
        meta["resourceId"] = str(result["id"])
    else:
        if result["truncated"] and result["count"] != limit:
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        meta["resourceIds"] = [str(item["id"]) for item in result["items"]]
    return build_tool_success(
        tool_name=name, data=result, trace_id=trace_id, meta=meta,
    ).model_dump(by_alias=True)


def register(mcp: Any) -> None:
    adapter = WorkOrderRestAdapter()

    async def execute(name, args, ctx):
        trace_id = str(uuid4())
        context = parse_delegation(ctx.headers, get_settings().mcp_service_key)
        if context is None:
            return _error(name, "UNAUTHENTICATED", trace_id)
        try:
            if name == "get_work_order":
                result = await adapter.get_work_order(DetailArguments(**args), context)
                await enrich_resource_labels(result, context, get_settings())
                return _success(name, result, context, trace_id)
            if name == "search_work_orders":
                arguments = SearchArguments(**args)
                result = await adapter.search_work_orders(arguments, context)
            elif name == "get_my_work_orders":
                arguments = MyWorkOrdersArguments(**args)
                result = await adapter.get_my_work_orders(arguments, context)
            else:
                return _error(name, "INVALID_INPUT", trace_id)
            await enrich_resource_labels(result, context, get_settings())
            return _success(name, result, context, trace_id, arguments.limit)
        except ValidationError:
            return _error(name, "INVALID_INPUT", trace_id)
        except WorkOrderToolError as exc:
            return _error(name, str(exc), trace_id)

    @mcp.tool()
    @adapt_tool_result
    async def get_work_order(workOrderId: Annotated[int, Field(gt=0, le=2**63-1, strict=True)], ctx: Context) -> dict[str, Any]:
        """권한이 있는 개별 작업지시를 조회한다."""
        return await execute("get_work_order", {"workOrderId": workOrderId}, ctx)

    @mcp.tool()
    @adapt_tool_result
    async def search_work_orders(
        title: Annotated[str, Field(max_length=100)] = "",
        status: Status | None = None, priority: Priority | None = None,
        assetId: Annotated[int | None, Field(gt=0, le=2**63-1, strict=True)] = None,
        limit: Annotated[int, Field(ge=1, le=50, strict=True)] = 10,
        *, ctx: Context,
    ) -> dict[str, Any]:
        """관리자 권한으로 작업지시 목록을 조회한다."""
        return await execute("search_work_orders", dict(title=title, status=status, priority=priority, assetId=assetId, limit=limit), ctx)

    @mcp.tool()
    @adapt_tool_result
    async def get_my_work_orders(
        title: Annotated[str, Field(max_length=100)] = "",
        status: Status | None = None, priority: Priority | None = None,
        assetId: Annotated[int | None, Field(gt=0, le=2**63-1, strict=True)] = None,
        limit: Annotated[int, Field(ge=1, le=50, strict=True)] = 10,
        *, ctx: Context,
    ) -> dict[str, Any]:
        """기술자 본인에게 배정된 작업지시 목록을 조회한다."""
        return await execute("get_my_work_orders", dict(title=title, status=status, priority=priority, assetId=assetId, limit=limit), ctx)
