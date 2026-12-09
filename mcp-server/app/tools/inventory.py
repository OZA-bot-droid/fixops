"""Inventory MCP 도구 (C 파트, 이도관). 조회 전용 — AI 는 재고를 바꾸지 않는다.

설계서 : contracts/mcp/inventory-tools.md (도구 이름·입력·출력·오류 규칙)
원본   : inventory-service REST API (contracts/openapi/inventory.yaml)
흐름   : ai-service ──MCP──▶ 이 도구 ──HTTP──▶ inventory-service(8084) ──▶ DB

이 파일이 하는 일은 세 가지뿐이다.
  1) AI 가 고른 입력(검색어, 개수)으로 Inventory REST 를 부른다.
  2) Inventory 응답을 도구 형식 {ok, data, toolName, traceId} 로 옮긴다.
  3) Inventory 오류를 도구 오류 {ok: false, error: {code, retryable}} 로 옮긴다.
권한 판단(어느 단지의 재고인가)은 하지 않는다. 그것은 Inventory(Java)가 매번 다시 확인한다.

등록 : server.py 에 register(mcp) 를 부르면 도구 3개가 MCP 서버에 올라간다.
"""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Annotated, Any

import httpx
from opentelemetry.trace import SpanKind, Status, StatusCode
from mcp.server.mcpserver import Context
from pydantic import Field, ValidationError

from app.core.mcp_result_adapter import adapt_tool_result
from app.core.telemetry import operation_span
from app.clients.http_client import (
    FixOpsHTTPClient,
    inventory_client_for_context,
    get_with_retry,
)
from app.core.delegated_context import delegated_headers
from app.core.tool_error_mapper import map_http_error
from app.schemas.tool_result import (
    build_tool_success,
    build_tool_failure,
)
from app.schemas.inventory import (
    PartStockResponse,
    PartPageResponse,
    LowStockPageResponse,
)

MAX_ITEMS = 50   # 목록은 최대 50건 (설계서 1장 출력 한도)
MAX_TEXT = 200   # 문자열은 200자까지. 넘으면 자르고 truncated: true


# ======================================================================
# 사용자 정보 (위임 컨텍스트)
# ======================================================================

# ======================================================================
# 도구 3개 (이름·설명·입력이 그대로 AI 에게 보인다 → 설명은 프롬프트처럼 분명하게)
# ======================================================================

async def get_part_stock(
    partId: Annotated[int, Field(strict=True, ge=1, description="부품 번호")],
    ctx: Context,
) -> dict[str, Any]:
    """부품 하나의 현재 재고 수량과 안전재고를 조회한다. 부품 번호를 알 때 쓴다.

    결과의 belowSafetyStock 이 true 면 안전재고보다 적게 남은 것이다.
    """

    result = await _call("get_part_stock", f"/inventory/parts/{partId}", params=None, ctx=ctx, response_model=PartStockResponse)
    if not result["ok"]:
        return result

    p, body = result["data"], result["body"]
    item, cut = _part(p, ["sku", "name", "quantity", "unit", "safetyStock", "status"])

    if p["id"] != partId:
        return _error("get_part_stock", "DEPENDENCY_UNAVAILABLE", False, None)

    item["belowSafetyStock"] = p["quantity"] < p["safetyStock"]
    data = {"partId": p.get("id"), **item}

    if cut:
        data["truncated"] = True

    return _ok("get_part_stock", data, resource_id=f"part:{p.get('id')}", body=body)


async def get_low_stock_parts(
    limit: Annotated[int, Field(strict=True, ge=1, le=MAX_ITEMS, description="최대 개수 (1~50)")] = 10,
    *, ctx: Context,
) -> dict[str, Any]:
    """안전재고보다 적게 남은 부품을 수량이 적은 순서로 조회한다. 발주가 필요한 부품을 찾을 때 쓴다."""

    result = await _call("get_low_stock_parts", "/inventory/parts",
                   params={"lowStockOnly": "true", "size": limit, "sort": "quantity,asc"}, ctx=ctx, response_model=LowStockPageResponse)

    if not result["ok"]:
        return result

    return _ok("get_low_stock_parts", _list(result["data"], ["sku", "name", "quantity", "safetyStock", "unit"]),
               resource_id="part:list", body=result["body"])


async def search_parts(
    query: Annotated[str | None, Field(min_length=1, max_length=100, description="SKU 또는 부품 이름의 일부. 목록 조회 시 생략")] = None,
    limit: Annotated[int, Field(strict=True, ge=1, le=MAX_ITEMS, description="최대 개수 (1~50)")] = 10,
    *, ctx: Context,
) -> dict[str, Any]:
    """활성 부품 목록과 조직의 현재 재고를 조회한다.

    전체 목록 요청에는 query를 생략하고, 특정 SKU 또는 이름 검색에는 query를 전달한다.
    최대 limit건을 반환한다.
    """

    params = {"size": limit, "status": "ACTIVE"}
    if query is not None:
        if not query.strip():
            return _error("search_parts", "INVALID_INPUT", False, None)
        params["q"] = query.strip()

    result = await _call(
        "search_parts",
        "/inventory/parts",
        params=params,
        ctx=ctx,
        response_model=PartPageResponse
    )
    if not result["ok"]:
        return result

    return _ok(
        "search_parts",
        _list(
            result["data"],
            ["sku", "name", "quantity", "unit", "status"],
        ),
        resource_id="part:list",
        body=result["body"],
    )


def register(mcp: Any) -> None:
    """Inventory의 읽기 전용 MCP Tool을 등록"""
    for tool in (get_part_stock, get_low_stock_parts, search_parts):
        mcp.tool()(adapt_tool_result(tool))


# ======================================================================
# 공통: Inventory 호출과 형식 변환
# ======================================================================

async def _call(tool_name: str, path: str, params: dict[str, Any] | None, *, ctx: Context, response_model: type) -> dict[str, Any]:
    """Inventory 를 부르고, 성공이면 {ok: True, data, body}, 실패면 도구 오류를 돌려준다."""

    delegated = delegated_headers(ctx)

    if delegated is None:
        return _error(tool_name, "UNAUTHENTICATED", retryable=False, trace_id=None)

    with operation_span(
        "mcp.inventory." + tool_name,
        kind=SpanKind.SERVER,
        incoming=ctx.headers or {},
    ) as span:
        result = await _call_authorized(
            tool_name,
            path,
            params,
            ctx=ctx,
            response_model=response_model,
            delegated=delegated
        )

        if not result["ok"]:
            span.set_status(Status(StatusCode.ERROR))

        return result


async def _call_authorized(
    tool_name,
    path,
    params,
    *,
    ctx,
    response_model,
    delegated,
):
    headers, scope_params = delegated

    allowed_params = {
        "get_part_stock": set(),
        "get_low_stock_parts": {
            "lowStockOnly",
            "size",
            "sort",
        },
        "search_parts": {
            "q",
            "size",
            "status",
        },
    }

    if (
        tool_name not in allowed_params
        or not set(params or {}).issubset(
            allowed_params[tool_name]
        )
    ):
        return _error(
            tool_name,
            "INVALID_INPUT",
            False,
            None,
        )

    request_params = {
        **(params or {}),
        **scope_params,
    }

    try:
        async with inventory_client_for_context(ctx) as client:
            body = await get_with_retry(
                FixOpsHTTPClient(client),
                path,
                params=request_params,
                headers=headers,
            )

    except httpx.HTTPError as exc:
        try:
            return map_http_error(
                exc=exc,
                tool_name=tool_name,
                trace_id=str(uuid.uuid4()),
            ).model_dump(by_alias=True)

        except (ValueError, TypeError):
            return _error(
                tool_name,
                "DEPENDENCY_UNAVAILABLE",
                False,
                None,
            )

    except ValueError:
        return _error(
            tool_name,
            "DEPENDENCY_UNAVAILABLE",
            False,
            None,
        )

    if (
        not isinstance(body, dict)
        or body.get("success") is not True
    ):
        return _error(
            tool_name,
            "DEPENDENCY_UNAVAILABLE",
            False,
            None,
        )

    try:
        data = response_model.model_validate(
            body.get("data")
        ).model_dump()

    except ValidationError:
        return _error(
            tool_name,
            "DEPENDENCY_UNAVAILABLE",
            False,
            None,
        )

    # 목록 응답의 데이터 정합성 검증
    if "content" in data:
        items = data["content"]

        if (
            len(items) > min(
                request_params.get("size", MAX_ITEMS),
                MAX_ITEMS,
            )
            or data["page"] != 0
            or data["totalElements"] < len(items)
            or len({
                item["id"]
                for item in items
            }) != len(items)
            or any(
                item["status"] != "ACTIVE"
                for item in items
            )
            or (
                tool_name == "get_low_stock_parts"
                and any(
                    item["quantity"] >= item["safetyStock"]
                    for item in items
                )
            )
        ):
            return _error(
                tool_name,
                "DEPENDENCY_UNAVAILABLE",
                False,
                None,
            )

    return {
        "ok": True,
        "data": data,
        "body": body,
    }


def _ok(tool_name: str, data: dict[str, Any], resource_id: str, body: dict[str, Any]) -> dict[str, Any]:
    return build_tool_success(
        tool_name=tool_name,
        data={
            **data,
            "sourceService": "inventory",
            "resourceId": resource_id,
            "checkedAt": body.get("timestamp") or _now(),
            "visibility": "organization",
        },
        trace_id=str(uuid.uuid4()),
    ).model_dump(by_alias=True)


def _error(tool_name: str, code: str, retryable: bool, trace_id: str | None) -> dict[str, Any]:
    return build_tool_failure(
        tool_name=tool_name,
        code=code,
        retryable=retryable,
        trace_id=trace_id or str(uuid.uuid4()),
    ).model_dump(by_alias=True)


def _list(page: dict[str, Any], fields: list[str]) -> dict[str, Any]:
    """Inventory 목록(PartPageResult) → 도구 목록 {items, count, truncated}."""

    content = page.get("content") or []
    items, cut = [], False

    for p in content[:MAX_ITEMS]:
        item, c = _part(p, fields)
        items.append({"partId": p.get("id"), **item})
        cut = cut or c

    total = page.get("totalElements", len(content))

    return {"items": items, "count": len(items), "truncated": cut or total > len(items)}


def _part(p: dict[str, Any], fields: list[str]) -> tuple[dict[str, Any], bool]:
    """부품 한 건에서 필요한 필드만 꺼낸다. 긴 문자열은 MAX_TEXT 에서 자른다."""
    out, cut = {}, False

    for f in fields:
        v = p.get(f)

        if isinstance(v, str) and len(v) > MAX_TEXT:
            v, cut = v[:MAX_TEXT], True
        out[f] = v

    return out, cut


def _now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
