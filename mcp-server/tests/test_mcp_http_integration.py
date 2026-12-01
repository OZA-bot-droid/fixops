from typing import Any

import httpx
import pytest

from mcp.client import Client
from mcp.server.mcpserver import MCPServer

from app.clients.http_client import FixOpsHTTPClient
from app.core.mcp_result_adapter import to_mcp_result
from app.services.http_tool_executor import execute_http_tool


@pytest.mark.asyncio
async def test_mcp_http_success():
    def handler(request: httpx.Request) -> httpx.Response:
        assert request.url.path == "/api/assets/100"

        return httpx.Response(
            status_code=200,
            json={
                "id": 100,
                "name": "Test Asset",
            },
        )

    transport = httpx.MockTransport(handler)

    server = MCPServer("FixOps Integration Test")

    @server.tool()
    async def get_test_asset() -> dict[str, Any]:
        async with httpx.AsyncClient(
            transport=transport,
            base_url="http://localhost:8082",
        ) as http_client:
            result = await execute_http_tool(
                http_client=FixOpsHTTPClient(http_client),
                tool_name="get_test_asset",
                path="/api/assets/100",
                trace_id="test-trace-001",
            )

            return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "get_test_asset",
            {},
        )

    assert response.is_error is False
    assert response.structured_content is not None
    assert response.structured_content["ok"] is True
    assert response.structured_content["data"]["id"] == 100
    assert response.structured_content["toolName"] == "get_test_asset"


@pytest.mark.parametrize(
    "status_code, expected_code",
    [
        (401, "UNAUTHENTICATED"),
        (403, "ORG_ACCESS_DENIED"),
        (503, "DEPENDENCY_UNAVAILABLE"),
    ],
)
@pytest.mark.asyncio
async def test_mcp_http_failure(
    status_code: int,
    expected_code: str,
):
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            status_code=status_code,
            json={"success": False},
        )

    transport = httpx.MockTransport(handler)

    server = MCPServer("FixOps Integration Test")

    @server.tool()
    async def get_test_asset() -> dict[str, Any]:
        async with httpx.AsyncClient(
            transport=transport,
            base_url="http://localhost:8082",
        ) as http_client:
            result = await execute_http_tool(
                http_client=FixOpsHTTPClient(http_client),
                tool_name="get_test_asset",
                path="/api/assets/100",
                trace_id="test-trace-002",
            )

            return to_mcp_result(result)

    async with Client(server) as client:
        response = await client.call_tool(
            "get_test_asset",
            {},
        )

    assert response.is_error is True

    error_text = " ".join(
        item.text
        for item in response.content
        if item.type == "text"
    )

    assert expected_code in error_text
    assert "test-trace-002" in error_text