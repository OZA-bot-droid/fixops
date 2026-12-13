"""Additive read-only MCP tools for reports and work orders."""
from datetime import UTC, datetime
from typing import Any

from mcp.server.mcpserver import Context
from pydantic import ValidationError

from app.clients.workorder_read_client import (
    ReadError,
    WorkOrderReadClient,
    validate_origin,
)
from app.core.config import get_settings
from app.core.delegation import parse_delegation
from app.core.workorder_resource_labels import enrich_resource_labels
from app.schemas.workorder_read import (
    AdminWorkOrderFilters,
    HistoryLimit,
    Id,
    ReportFilters,
    WorkOrderFilters,
)


def create_read_http_client(base_url):
    # Share the project's cookie/proxy/redirect policy and configured timeout.
    from app.clients.http_client import create_http_client
    return create_http_client(base_url=base_url)


async def _execute(name, ctx, *args, resource_type, detail=False, history=False):
    settings = get_settings()
    context = parse_delegation(ctx.headers, settings.mcp_service_key)
    if context is None:
        return {"ok": False, "error": {"code": "UNAUTHENTICATED", "retryable": False}}
    try:
        validate_origin(settings.workorder_service_url)
        async with create_read_http_client(settings.workorder_service_url) as http:
            client = WorkOrderReadClient(http, context)
            data = await getattr(client, name)(*args)
        if not history:
            await enrich_resource_labels(data, context, settings)
        meta = {
            "sourceService": "workorder",
            "visibility": "complex" if context.complex_id is not None else "organization",
            "checkedAt": datetime.now(UTC).isoformat().replace("+00:00", "Z"),
            # Distinguish report IDs from work-order IDs: never use report IDs
            # as input to the existing work-order authorization recheck.
            "resourceType": resource_type,
            "organizationId": context.organization_id,
            "complexId": context.complex_id,
        }
        if detail:
            meta["resourceId"] = str(data["id"])
        elif history:
            meta["resourceId"] = str(data["workOrderId"])
        else:
            meta["resourceIds"] = [str(row["id"]) for row in data["items"]]
        return {"ok": True, "data": data, "meta": meta}
    except ValidationError:
        return {"ok": False, "error": {"code": "INVALID_INPUT", "retryable": False}}
    except ReadError as exc:
        return {"ok": False, "error": {"code": exc.code, "retryable": exc.retryable}}


def register(mcp: Any) -> None:
    @mcp.tool()
    async def list_reports(*, ctx: Context, filters: ReportFilters = ReportFilters()) -> dict[str, Any]:
        """관리자·기술자 신고 목록을 페이지 단위로 조회. 기술자는 접수 가능한 REPORTED 신고만 조회 가능."""
        return await _execute("list_reports", ctx, filters, resource_type="report")

    @mcp.tool()
    async def list_my_reports(*, ctx: Context, filters: ReportFilters = ReportFilters()) -> dict[str, Any]:
        """현재 인증된 사용자가 직접 등록한 신고 목록을 조회. 예약 정보는 별도 Booking Tool 사용."""
        return await _execute("list_my_reports", ctx, filters, resource_type="report")

    @mcp.tool()
    async def get_report(reportId: Id, *, ctx: Context) -> dict[str, Any]:
        """관리자·기술자의 권한이 있는 신고 상세 조회. 권한이 허용한 관련 회원 표시 이름을 반환하며 기타 개인정보·예약·첨부파일은 제외."""
        return await _execute("get_report", ctx, reportId, resource_type="report", detail=True)

    @mcp.tool()
    async def get_my_report(reportId: Id, *, ctx: Context) -> dict[str, Any]:
        """인증된 사용자가 직접 등록한 신고의 상세 조회. 다른 사람의 신고는 조회할 수 없음."""
        return await _execute("get_my_report", ctx, reportId, resource_type="report", detail=True)

    @mcp.tool()
    async def list_work_orders(*, ctx: Context, filters: AdminWorkOrderFilters = AdminWorkOrderFilters()) -> dict[str, Any]:
        """관리자 작업지시 목록 페이지 조회. 위치·설비·상태·우선순위·담당자 ID로 필터링 가능."""
        return await _execute("list_work_orders", ctx, filters, resource_type="workOrder")

    @mcp.tool()
    async def list_my_work_orders(*, ctx: Context, filters: WorkOrderFilters = WorkOrderFilters()) -> dict[str, Any]:
        """기술자 본인에게 현재 배정된 작업지시 목록 페이지 조회."""
        return await _execute("list_my_work_orders", ctx, filters, resource_type="workOrder")

    @mcp.tool()
    async def get_work_order_status_history(workOrderId: Id, limit: HistoryLimit = 20, *, ctx: Context) -> dict[str, Any]:
        """권한 있는 작업지시의 상태 변경 이력 조회. 최신순, 최대 50건. 방문 예약 이력과는 별개."""
        return await _execute("get_work_order_status_history", ctx, workOrderId, limit,
                              resource_type="workOrder", history=True)

    @mcp.tool()
    async def get_work_order_assignment_history(workOrderId: Id, limit: HistoryLimit = 20, *, ctx: Context) -> dict[str, Any]:
        """관리자만 조회 가능한 기술자 배정·재배정 이력. 최신순, 최대 50건."""
        return await _execute("get_work_order_assignment_history", ctx, workOrderId, limit,
                              resource_type="workOrder", history=True)
