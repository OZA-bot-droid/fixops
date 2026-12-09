<<<<<<< HEAD
"""WorkOrder MCP Tool — 작업지시 목록 및 제목 검색."""

from datetime import datetime, timezone
from typing import Annotated, Any
from uuid import uuid4

from mcp.server.mcpserver import Context
from pydantic import Field

from app.clients.workorder_client import (
    WorkOrderClientError,
    WorkOrderRestClient,
    create_workorder_http_client,
)

from app.core.booking_context import (
    get_booking_context,
)

from app.schemas.tool_result import (
    build_tool_failure,
)

from app.schemas.workorder import (
    MAX_PAGE_SIZE,
)


TOOL_NAME = "search_work_orders"


def _failure(
    *,
    code: str,
    retryable: bool,
    trace_id: str,
) -> dict[str, Any]:

    result = build_tool_failure(
        tool_name=TOOL_NAME,
        code=code,
        retryable=retryable,
        trace_id=trace_id,
    )

    return result.model_dump(
        mode="json",
        by_alias=True,
    )


async def search_work_orders(
    query: Annotated[
        str,
        Field(
            max_length=200,
            description="검색할 작업지시 제목의 일부",
        ),
    ] = "",

    page: Annotated[
        int,
        Field(
            strict=True,
            ge=0,
            le=2**31 - 1,
            description="페이지 번호, 0부터 시작",
        ),
    ] = 0,

    size: Annotated[
        int,
        Field(
            strict=True,
            ge=1,
            le=MAX_PAGE_SIZE,
            description="페이지당 작업지시 개수 (1~20)",
        ),
    ] = 10,

    *,
    ctx: Context,

) -> dict[str, Any]:

    """작업지시 목록을 조회하거나 제목으로 검색한다.

    관리자에게는 권한이 있는 조직 및 단지의
    작업지시를 반환한다.

    기술자에게는 본인에게 배정된 작업지시만 반환한다.

    query를 생략하면 작업지시 목록을 반환한다.

    작업지시 ID를 모르는 상태에서 예약 가능 시간을
    조회하려면 이 도구를 먼저 사용한다.

    여러 작업지시가 검색되면 사용자에게 후보를 보여주고
    원하는 작업지시를 선택하도록 한다.

    일반 사용자는 본인 신고 조회 도구를 이용해야 한다.

    이 도구는 작업지시 또는 예약을 생성하거나 변경하지 않는다.
    """

    trace_id = str(uuid4())

    # 1. AI → MCP 위임 인증 검증
    delegated = get_booking_context(ctx)

    if delegated is None:

        return _failure(
            code="UNAUTHENTICATED",
            retryable=False,
            trace_id=trace_id,
        )

    # 2. WorkOrder REST API 호출
    try:

        async with create_workorder_http_client() as client:

            workorder_client = WorkOrderRestClient(
                client,
            )

            response = await workorder_client.search_work_orders(
                bearer=delegated.bearer,
                organization_id=delegated.organization_id,
                complex_id=delegated.complex_id,
                query=query,
                page=page,
                size=size,
            )

    except WorkOrderClientError as error:

        return _failure(
            code=error.code,
            retryable=error.retryable,
            trace_id=trace_id,
        )

    except (ValueError, TypeError):

        return _failure(
            code="DEPENDENCY_UNAVAILABLE",
            retryable=False,
            trace_id=trace_id,
        )

    # 3. 작업지시 응답 변환
    result_page = response.page

    items = [
        {
            "workOrderId": item.id,
            "title": item.title,
            "status": item.status,
            "estimatedDurationMinutes":
                item.estimatedDurationMinutes,
            "assignedTo": item.assignedTo,
        }
        for item in result_page.content
    ]

    # 4. 응답 시각
    checked_at = (
        response.checked_at
        or datetime.now(timezone.utc)
        .isoformat()
        .replace("+00:00", "Z")
    )

    # 5. 기존 MCP 응답 계약에 맞춰 반환
    return {
        "ok": True,
        "data": {
            "items": items,
            "page": result_page.number,
            "size": result_page.size,
            "count": len(items),
            "totalElements": result_page.totalElements,
            "totalPages": result_page.totalPages,
            "hasNext": (
                result_page.number + 1
                < result_page.totalPages
            ),
        },
        "meta": {
            "sourceService": "workorder",
            "resourceId": "workorder:list",
            "checkedAt": checked_at,
            "visibility": "ORG",
        },
    }


def register(mcp: Any) -> None:

    """WorkOrder MCP Tool 등록."""

    mcp.tool()(search_work_orders)
=======
"""Read-only WorkOrder MCP tools. Authorization remains downstream."""
from datetime import datetime, timezone
import os
from typing import Annotated, Any, Literal
import httpx
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from mcp.server.mcpserver import Context
from app.core.config import get_settings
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


def _error(code):
    if code not in ("INVALID_INPUT", "UNAUTHENTICATED", "ORG_ACCESS_DENIED",
                    "RESOURCE_NOT_FOUND", "DEPENDENCY_UNAVAILABLE", "RATE_LIMITED"):
        code = "DEPENDENCY_UNAVAILABLE"
    return {"ok": False, "error": {"code": code, "retryable": code in ("DEPENDENCY_UNAVAILABLE", "RATE_LIMITED")}}


def _success(name, result, context, limit=None):
    meta = {"sourceService": "workorder",
            "checkedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
            "visibility": "complex" if context.complex_id is not None else "organization"}
    if name == "get_work_order":
        meta["resourceId"] = str(result["id"])
    else:
        if result["truncated"] and result["count"] != limit:
            raise WorkOrderToolError("DEPENDENCY_UNAVAILABLE")
        meta["resourceIds"] = [str(item["id"]) for item in result["items"]]
    return {"ok": True, "data": result, "meta": meta}


def register(mcp: Any) -> None:
    adapter = WorkOrderRestAdapter()

    async def execute(name, args, ctx):
        context = parse_delegation(ctx.headers, get_settings().mcp_service_key)
        if context is None:
            return _error("UNAUTHENTICATED")
        try:
            if name == "get_work_order":
                result = await adapter.get_work_order(DetailArguments(**args), context)
                return _success(name, result, context)
            if name == "search_work_orders":
                arguments = SearchArguments(**args)
                result = await adapter.search_work_orders(arguments, context)
            elif name == "get_my_work_orders":
                arguments = MyWorkOrdersArguments(**args)
                result = await adapter.get_my_work_orders(arguments, context)
            else:
                return _error("INVALID_INPUT")
            return _success(name, result, context, arguments.limit)
        except ValidationError:
            return _error("INVALID_INPUT")
        except WorkOrderToolError as exc:
            return _error(str(exc))

    @mcp.tool()
    async def get_work_order(workOrderId: Annotated[int, Field(gt=0, le=2**63-1, strict=True)], ctx: Context) -> dict[str, Any]:
        """권한이 있는 개별 작업지시를 조회한다."""
        return await execute("get_work_order", {"workOrderId": workOrderId}, ctx)

    @mcp.tool()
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
    async def get_my_work_orders(
        title: Annotated[str, Field(max_length=100)] = "",
        status: Status | None = None, priority: Priority | None = None,
        assetId: Annotated[int | None, Field(gt=0, le=2**63-1, strict=True)] = None,
        limit: Annotated[int, Field(ge=1, le=50, strict=True)] = 10,
        *, ctx: Context,
    ) -> dict[str, Any]:
        """기술자 본인에게 배정된 작업지시 목록을 조회한다."""
        return await execute("get_my_work_orders", dict(title=title, status=status, priority=priority, assetId=assetId, limit=limit), ctx)
>>>>>>> feature/bigchange
