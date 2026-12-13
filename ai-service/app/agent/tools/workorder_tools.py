"""검증된 사용자 범위의 읽기 전용 WorkOrder Tool 생성."""
from langchain_core.tools import tool

from app.agent.tools.mcp_tool_executor import McpToolExecutor, build_mcp_headers
from app.conversations.access import require_workorder_sources
from app.core.config import get_settings
from app.integrations.mcp_client import invoke_tool
from app.integrations.workorder_arguments import (
    Priority,
    Status,
    WorkOrderDetailArguments,
    WorkOrderSearchArguments,
)
from app.schemas.auth import VerifiedUserContext


def create_workorder_tools(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    sources: list[dict],
) -> list:
    """역할별 목록 조회와 개별 작업지시 조회만 제공한다."""
    settings = get_settings()
    if (not settings.mcp_tools_enabled or user.account_type != "PERSONAL"
            or user.role not in ("ADMIN", "TECHNICIAN")):
        return []

    list_name = "search_work_orders" if user.role == "ADMIN" else "get_my_work_orders"
    headers = build_mcp_headers(
        user=user, complex_id=complex_id, access_token=access_token,
        service_key=settings.mcp_service_key,
    )

    async def authorize_dependencies(dependencies: list[dict]) -> None:
        await require_workorder_sources(user, complex_id, access_token, dependencies)

    executor = McpToolExecutor(
        source_service="workorder",
        allowed_tools=frozenset({list_name, "get_work_order"}),
        headers=headers,
        invoke_tool=invoke_tool,
        authorize_dependencies=authorize_dependencies,
        sources=sources,
    )

    @tool("get_work_order", args_schema=WorkOrderDetailArguments)
    async def get_work_order(workOrderId: int) -> str:
        """현재 접근 권한이 있는 작업지시의 상태와 상세 정보를 조회한다."""
        return await executor.invoke("get_work_order", {"workOrderId": workOrderId})

    async def search(title: str, status: Status | None, priority: Priority | None,
                     assetId: int | None, limit: int) -> str:
        args = WorkOrderSearchArguments(
            title=title, status=status, priority=priority, assetId=assetId, limit=limit,
        )
        return await executor.invoke(list_name, args.model_dump(exclude_none=True))

    @tool("search_work_orders", args_schema=WorkOrderSearchArguments)
    async def search_work_orders(title: str = "", status: Status | None = None,
                                 priority: Priority | None = None,
                                 assetId: int | None = None, limit: int = 10) -> str:
        """관리자 권한으로 현재 조직·단지의 작업지시를 검색한다."""
        return await search(title, status, priority, assetId, limit)

    @tool("get_my_work_orders", args_schema=WorkOrderSearchArguments)
    async def get_my_work_orders(title: str = "", status: Status | None = None,
                                 priority: Priority | None = None,
                                 assetId: int | None = None, limit: int = 10) -> str:
        """기술자 본인에게 배정된 현재 작업지시를 검색한다."""
        return await search(title, status, priority, assetId, limit)

    return [get_work_order, search_work_orders if user.role == "ADMIN" else get_my_work_orders]
