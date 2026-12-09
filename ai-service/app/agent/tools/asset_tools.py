"""검증된 사용자 접근 범위에 대한 읽기 전용 Asset MCP Tool을 생성"""

import json
from typing import Annotated

from langchain_core.tools import tool
from pydantic import Field

from app.core.config import get_settings
from app.schemas.auth import VerifiedUserContext

from app.agent.tools.mcp_tool_executor import (
    McpToolExecutor,
    build_mcp_headers,
)

from app.integrations.mcp_client import invoke_tool
from app.integrations.asset_response import ALLOWED_ASSET_TOOLS
from app.integrations.asset_arguments import (
    GetAssetInfoArgument,
    SearchAssetsArgument,
)


def create_asset_tools(
    *,
    user: VerifiedUserContext,
    complex_id: int | None,
    access_token: str,
    sources: list[dict] | None = None,
) -> list:
    """사용자의 Role과 접근 범위에 따라 Asset Tool을 생성."""

    settings = get_settings()

    if (
        not settings.mcp_tools_enabled
        or user.role not in ("ADMIN", "TECHNICIAN")
    ):
        return []

    headers = build_mcp_headers(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        service_key=settings.mcp_service_key,
    )

    executor = McpToolExecutor(
        source_service="asset",
        allowed_tools=ALLOWED_ASSET_TOOLS,
        headers=headers,
        invoke_tool=invoke_tool,
        sources=sources,
    )

    @tool(
        "get_asset_info",
        args_schema=GetAssetInfoArgument,
    )
    async def get_asset_info(
        assetId: int,
    ) -> str:
        """설비 ID를 기준으로 현재 조직·단지의 설비 상세 정보를 조회."""

        return await executor.invoke(
            "get_asset_info",
            {"assetId": assetId},
        )

    @tool(
        "search_assets",
        args_schema=SearchAssetsArgument,
    )
    async def search_assets(
        query: Annotated[
            str,
            Field(min_length=1, max_length=100),
        ],
        complexId: int | None = None,
        limit: Annotated[int, Field(ge=1, le=50)] = 10,
    ) -> str:
        """현재 조직·단지에서 설비명, 설비 코드, 카테고리 및 설명을 검색."""

        query = query.strip()

        if not query:
            return json.dumps({
                "ok": False,
                "error": {
                    "code": "INVALID_INPUT",
                    "retryable": False,
                },
            })

        arguments = {
            "query": query,
            "limit": limit,
        }

        if complexId is not None:
            arguments["complexId"] = complexId

        return await executor.invoke(
            "search_assets",
            arguments,
        )

    return [
        get_asset_info,
        search_assets,
    ]
