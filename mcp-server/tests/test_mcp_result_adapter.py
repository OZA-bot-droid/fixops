from typing import Any

import pytest

from mcp.client import Client
from mcp.server.mcpserver import MCPServer

from app.core.mcp_result_adapter import to_mcp_result
from app.schemas.tool_result import (
    build_tool_failure,
    build_tool_success,
)


@pytest.mark.asyncio
async def test_mcp_tool_success():
    server = MCPServer("FixOps Test Server")

    @server.tool()
    def test_success() -> dict[str, Any]:
        result = build_tool_success(
            tool_name="test_success",
            data={"id": 100, "name": "Test Asset"},
            trace_id="test-trace-001",
        )

        return result.model_dump(
            mode="json",
            by_alias=True,
        )

    async with Client(server) as client:
        response = await client.call_tool(
            "test_success",
            {},
        )

    assert response.is_error is False
    assert response.structured_content is not None
    assert response.structured_content["ok"] is True
    assert response.structured_content["data"]["id"] == 100


@pytest.mark.asyncio
async def test_mcp_tool_failure():
    server = MCPServer("FixOps Test Server")

    @server.tool()
    def test_failure() -> dict:
        result = build_tool_failure(
            tool_name="test_failure",
            code="DEPENDENCY_UNAVAILABLE",
            retryable=True,
            trace_id="test-trace-002",
        )
        return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "test_failure",
            {},
        )

    assert response.is_error is True

    error_text = " ".join(
        item.text
        for item in response.content
        if item.type == "text"
    )

    assert "DEPENDENCY_UNAVAILABLE" in error_text
    assert "test-trace-002" in error_text


@pytest.mark.asyncio
async def test_mcp_permission_failure():
    server = MCPServer("FixOps Test Server")

    @server.tool()
    def test_permission() -> dict:
        result = build_tool_failure(
            tool_name="test_permission",
            code="ORG_ACCESS_DENIED",
            retryable=False,
            trace_id="test-trace-003",
        )
        return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "test_permission",
            {},
        )

    assert response.is_error is True

    error_text = " ".join(
        item.text
        for item in response.content
        if item.type == "text"
    )

    assert "ORG_ACCESS_DENIED" in error_text
    assert '"retryable": false' in error_text
