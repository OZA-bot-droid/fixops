from types import SimpleNamespace

import pytest

from app.agent.orchestrator import run_agent
from app.core.exceptions import MCPConnectionError
from app.schemas.auth import VerifiedUserContext


# MCP 연결 진입 실패가 MCPConnectionError로 변환되는지
@pytest.mark.asyncio
async def test_mcp_connection_failure(monkeypatch):
    class FailingAdapter:
        def __init__(self, url):
            self.url = url

        async def __aenter__(self):
            raise RuntimeError("Connection unavailable")

        async def __aexit__(
            self, exc_type, exc_value, traceback
        ):
            return False

    monkeypatch.setattr(
        "app.agent.orchestrator.MCPAdapter",
        FailingAdapter,
    )

    monkeypatch.setattr(
        "app.agent.orchestrator.get_settings",
        lambda: SimpleNamespace(
            mcp_server_url="http://localhost:8090/mcp",
            mcp_allowed_tools="get_asset_info",
            mcp_tools_enabled=True,
            agent_timeout_seconds=60,
            agent_recursion_limit=16,
        ),
    )

    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role="ADMIN",
    )

    with pytest.raises(MCPConnectionError):
        await run_agent("설비 상태를 알려줘", user)


# Tool 목록 조회 실패가 동일한 도메인 예외로 변환되는지
@pytest.mark.asyncio
async def test_mcp_tool_discovery_failure(monkeypatch):
    class FailingAdapter:
        def __init__(self, url):
            self.url = url

        async def __aenter__(self):
            return self

        async def __aexit__(
            self, exc_type, exc_value, traceback
        ):
            return False

        async def list_tools(self):
            raise RuntimeError("Tool discovery failed")

    monkeypatch.setattr(
        "app.agent.orchestrator.MCPAdapter",
        FailingAdapter,
    )

    monkeypatch.setattr(
        "app.agent.orchestrator.get_settings",
        lambda: SimpleNamespace(
            mcp_server_url="http://localhost:8090/mcp",
            mcp_allowed_tools="get_asset_info",
            mcp_tools_enabled=True,
            agent_timeout_seconds=60,
            agent_recursion_limit=16,
        ),
    )

    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role="ADMIN",
    )

    with pytest.raises(MCPConnectionError):
        await run_agent("설비 목록을 알려줘", user)
