"""Read-only Report/WorkOrder REST client; downstream Java authorizes every GET."""
import json

import httpx
from pydantic import TypeAdapter, ValidationError

from app.core.delegation import DelegatedContext
from app.schemas.workorder_read import (
    AdminWorkOrderFilters,
    AssignmentHistory,
    HistoryLimit,
    Id,
    PageEnvelope,
    Record,
    ReportFilters,
    ReportRecord,
    StatusHistory,
    WorkOrderFilters,
    WorkOrderRecord,
    instant,
)

MAX_RESPONSE_BYTES = 2 * 1024 * 1024
ERROR_MAP = {
    400: ("INVALID_INPUT", False),
    401: ("UNAUTHENTICATED", False),
    403: ("ORG_ACCESS_DENIED", False),
    404: ("RESOURCE_NOT_FOUND", False),
    429: ("RATE_LIMITED", True),
    500: ("DEPENDENCY_UNAVAILABLE", True),
    502: ("DEPENDENCY_UNAVAILABLE", True),
    503: ("DEPENDENCY_UNAVAILABLE", True),
    504: ("DEPENDENCY_UNAVAILABLE", True),
}


class ReadError(RuntimeError):
    def __init__(self, code="DEPENDENCY_UNAVAILABLE", retryable=False):
        super().__init__(code)
        self.code = code
        self.retryable = retryable


def validate_origin(value):
    try:
        url = httpx.URL(value)
        if (url.scheme not in ("http", "https") or not url.host or url.userinfo
                or url.query or url.fragment or url.path not in ("", "/")):
            raise ValueError("Invalid service origin")
    except (TypeError, ValueError, httpx.InvalidURL):
        raise ReadError() from None


def validate_id(value):
    try:
        return TypeAdapter(Id).validate_python(value)
    except ValidationError:
        raise ReadError("INVALID_INPUT") from None


class WorkOrderReadClient:
    def __init__(self, client: httpx.AsyncClient, context: DelegatedContext):
        validate_origin(str(client.base_url))
        self.client = client
        self.context = context

    async def _get(self, path, params=None):
        try:
            # Stream and cap even an unpaginated history response. No forwarding
            # MCP key, user-supplied URL, raw errors, redirects or role fallback.
            async with self.client.stream(
                "GET", path, params=params,
                headers=self.context.authorization_headers(),
                follow_redirects=False,
            ) as response:
                if response.status_code != 200:
                    raise ReadError(*ERROR_MAP.get(response.status_code,
                                                   ("DEPENDENCY_UNAVAILABLE", False)))
                body = bytearray()
                async for chunk in response.aiter_bytes():
                    if len(body) + len(chunk) > MAX_RESPONSE_BYTES:
                        raise ReadError()
                    body.extend(chunk)
            payload = json.loads(body)
        except httpx.RequestError:
            raise ReadError(retryable=True) from None
        except (ValueError, UnicodeError):
            raise ReadError() from None
        if not isinstance(payload, dict) or payload.get("success") is not True or "data" not in payload:
            raise ReadError()
        return payload["data"]

    def _record(self, model: type[Record], raw):
        try:
            result = model.model_validate(raw)
        except ValidationError:
            raise ReadError() from None
        if (result.organizationId != self.context.organization_id
                or result.complexId != self.context.complex_id):
            raise ReadError()
        return result.model_dump()

    async def _detail(self, path, resource_id, model):
        result = self._record(model, await self._get(path))
        if result["id"] != resource_id:
            raise ReadError()
        return result

    async def _page(self, path, filters, model, *, owner_field=None):
        data = await self._get(path, {**self.context.scope_params(), **filters.params()})
        try:
            page = PageEnvelope.model_validate(data)
        except ValidationError:
            raise ReadError() from None
        expected_count = max(0, min(filters.size, page.totalElements - filters.page * filters.size))
        if (page.number != filters.page or page.size != filters.size
                or page.totalPages != (page.totalElements + filters.size - 1) // filters.size
                or len(page.content) != expected_count):
            raise ReadError()
        items = [self._record(model, row) for row in page.content]
        if len({row["id"] for row in items}) != len(items):
            raise ReadError()
        for row, raw in zip(items, page.content):
            for name in ("locationId", "status", "assetId", "priority", "assignedTo"):
                value = getattr(filters, name, None)
                # Java ignores the status filter for technician report lists.
                # Never silently return rows that contradict the requested filter.
                if value is not None and (type(raw.get(name)) is not type(value) or raw[name] != value):
                    raise ReadError()
            if owner_field is not None:
                try:
                    validate_id(raw.get(owner_field))
                except ReadError:
                    raise ReadError() from None
        # Ownership is verified by Java, not inferred by parsing a JWT.
        if owner_field and len({row[owner_field] for row in page.content}) > 1:
            raise ReadError()
        return {"items": items, "count": len(items), "page": page.number,
                "size": page.size, "totalElements": page.totalElements,
                "totalPages": page.totalPages, "truncated": page.number + 1 < page.totalPages}

    async def list_reports(self, filters: ReportFilters):
        return await self._page("/work-orders/report", filters, ReportRecord)

    async def list_my_reports(self, filters: ReportFilters):
        return await self._page("/work-orders/report/my", filters, ReportRecord, owner_field="reportedBy")

    async def get_report(self, report_id):
        report_id = validate_id(report_id)
        return await self._detail(f"/work-orders/report/{report_id}", report_id, ReportRecord)

    async def get_my_report(self, report_id):
        report_id = validate_id(report_id)
        return await self._detail(f"/work-orders/report/my/{report_id}", report_id, ReportRecord)

    async def list_work_orders(self, filters: AdminWorkOrderFilters):
        return await self._page("/work-orders", filters, WorkOrderRecord)

    async def list_my_work_orders(self, filters: WorkOrderFilters):
        return await self._page("/work-orders/my", filters, WorkOrderRecord, owner_field="assignedTo")

    async def _history(self, work_order_id, limit, path, model):
        work_order_id = validate_id(work_order_id)
        try:
            limit = TypeAdapter(HistoryLimit).validate_python(limit)
        except ValidationError:
            raise ReadError("INVALID_INPUT") from None
        # History DTOs carry no organization/complex. Authorize and verify the
        # parent within the delegated scope before querying the history itself.
        parent = f"/work-orders/{work_order_id}"
        await self._detail(parent, work_order_id, WorkOrderRecord)
        raw = await self._get(f"{parent}/{path}")
        if not isinstance(raw, list):
            raise ReadError()
        try:
            rows = [model.model_validate(row) for row in raw]
        except ValidationError:
            raise ReadError() from None
        if (any(row.workOrderId != work_order_id for row in rows)
                or len({row.id for row in rows}) != len(rows)):
            raise ReadError()
        # Re-check scope/current assignment before releasing the history.
        # This reduces, but cannot eliminate, a distributed authorization race.
        await self._detail(parent, work_order_id, WorkOrderRecord)
        rows.sort(key=lambda row: (instant(row.createdAt), row.id), reverse=True)
        return {"workOrderId": work_order_id, "items": [r.model_dump() for r in rows[:limit]],
                "count": min(limit, len(rows)), "totalElements": len(rows),
                "truncated": len(rows) > limit}

    async def get_work_order_status_history(self, work_order_id, limit=20):
        return await self._history(work_order_id, limit, "history", StatusHistory)

    async def get_work_order_assignment_history(self, work_order_id, limit=20):
        return await self._history(work_order_id, limit, "assignment-history", AssignmentHistory)
