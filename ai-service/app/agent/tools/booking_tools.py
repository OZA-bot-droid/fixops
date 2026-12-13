"""검증된 사용자 범위의 방문 가능 시간 조회 Tool 생성."""
from langchain_core.tools import tool

from app.agent.tools.mcp_tool_executor import McpToolExecutor, build_mcp_headers
from app.conversations.access import require_workorder_sources
from app.core.config import get_settings
from app.integrations.booking_arguments import BookingAvailabilityArguments
from app.integrations.booking_response import ALLOWED_BOOKING_TOOLS
from app.integrations.mcp_client import invoke_tool
from app.schemas.auth import VerifiedUserContext


def create_booking_tools(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    sources: list[dict],
) -> list:
    """예약 변경 기능 없이 방문 가능 시간 조회만 제공한다."""
    settings = get_settings()
    if (
        not settings.mcp_tools_enabled
        or not settings.booking_tools_enabled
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

    async def authorize_dependencies(dependencies: list[dict]) -> None:
        # 기존 Booking 권한 검증 및 대화 이력의 권한 정책을 재사용한다.
        await require_workorder_sources(user, complex_id, access_token, dependencies)

    executor = McpToolExecutor(
        source_service="workorder",
        allowed_tools=ALLOWED_BOOKING_TOOLS,
        headers=headers,
        invoke_tool=invoke_tool,
        authorize_dependencies=authorize_dependencies,
        sources=sources,
    )

    @tool("get_available_slots", args_schema=BookingAvailabilityArguments)
    async def get_available_slots(workOrderId: int, date: str) -> str:
        """작업지시 ID와 YYYY-MM-DD 날짜로 방문 가능 시간을 조회한다.

        예약 생성, 변경 또는 확정은 수행하지 않는다.
        """
        return await executor.invoke(
            "get_available_slots", {"workOrderId": workOrderId, "date": date},
        )

    return [get_available_slots]
