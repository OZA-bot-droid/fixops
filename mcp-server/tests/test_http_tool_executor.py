import httpx
import pytest

from app.clients.http_client import FixOpsHTTPClient
from app.services.http_tool_executor import execute_http_tool


@pytest.mark.asyncio
async def test_execute_http_tool_success():
    def handler(request: httpx.Request) -> httpx.Response:
        assert request.url.path == "/api/assets/100"
        assert request.headers["Authorization"] == "Bearer test-token"

        return httpx.Response(
            status_code=200,
            json={
                "id": 100,
                "name": "Test Asset",
            },
        )

    transport = httpx.MockTransport(handler)

    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://localhost:8082",
    ) as client:
        result = await execute_http_tool(
            http_client=FixOpsHTTPClient(client),
            tool_name="get_asset_info",
            path="/api/assets/100",
            trace_id="test-trace-001",
            headers={
                "Authorization": "Bearer test-token",
            },
        )

    assert result.ok is True
    assert result.data["id"] == 100
    assert result.tool_name == "get_asset_info"
    assert result.trace_id == "test-trace-001"


@pytest.mark.parametrize(
    "status_code, expected_code, retryable",
    [
        (401, "UNAUTHENTICATED", False),
        (403, "ORG_ACCESS_DENIED", False),
        (404, "RESOURCE_NOT_FOUND", False),
        (503, "DEPENDENCY_UNAVAILABLE", True),
         (504, "DEPENDENCY_TIMEOUT", True),
    ],
)
@pytest.mark.asyncio
async def test_execute_http_tool_status_error(
    status_code: int,
    expected_code: str,
    retryable: bool,
):
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            status_code=status_code,
            json={"success": False},
        )

    transport = httpx.MockTransport(handler)

    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://localhost:8082",
    ) as client:
        result = await execute_http_tool(
            http_client=FixOpsHTTPClient(client),
            tool_name="get_asset_info",
            path="/api/assets/100",
            trace_id="test-trace-002",
        )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is retryable



@pytest.mark.parametrize(
    "error_type, expected_code",
    [
        (httpx.ConnectError, "DEPENDENCY_UNAVAILABLE"),
        (httpx.ReadTimeout, "DEPENDENCY_TIMEOUT"),
        (httpx.ConnectTimeout, "DEPENDENCY_TIMEOUT"),
        (httpx.WriteTimeout, "DEPENDENCY_TIMEOUT"),
        (httpx.PoolTimeout, "DEPENDENCY_TIMEOUT"),
    ],
)
@pytest.mark.asyncio
async def test_execute_http_tool_network_error(
    error_type,
    expected_code,
):
    def handler(request: httpx.Request) -> httpx.Response:
        raise error_type(
            "Network failure",
            request=request,
        )

    transport = httpx.MockTransport(handler)

    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://localhost:8082",
    ) as client:
        result = await execute_http_tool(
            http_client=FixOpsHTTPClient(client),
            tool_name="get_asset_info",
            path="/api/assets/100",
            trace_id="test-trace-003",
        )

    assert result.ok is False
    assert result.error.code == expected_code
    assert result.error.retryable is True

@pytest.mark.asyncio
async def test_execute_http_tool_unsupported_conflict():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(status_code=409)

    transport = httpx.MockTransport(handler)

    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://localhost:8082",
    ) as client:
        with pytest.raises(
            ValueError,
            match="Unsupported upstream HTTP status",
        ):
            await execute_http_tool(
                http_client=FixOpsHTTPClient(client),
                tool_name="get_asset_info",
                path="/api/assets/100",
                trace_id="test-trace-004",
            )


@pytest.mark.parametrize(
    "error_type",
    [
        httpx.ConnectError,
        httpx.ReadError,
        httpx.WriteError,
        httpx.RemoteProtocolError,
    ],
)
def test_network_error_is_retryable(error_type):
    from app.core.tool_error_mapper import map_http_error

    result = map_http_error(
        exc=error_type("Network failure"),
        tool_name="search_parts",
        trace_id="test-trace",
    ).model_dump(by_alias=True)

    assert result["ok"] is False
    assert result["error"]["code"] == "DEPENDENCY_UNAVAILABLE"
    assert result["error"]["retryable"] is True
