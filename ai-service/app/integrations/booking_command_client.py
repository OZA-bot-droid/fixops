"""Private booking gateway transport; never add commands to the Agent allowlist."""
import asyncio
import json
from urllib.parse import urlsplit

import httpx2
from mcp import Client
from mcp.client.streamable_http import streamable_http_client

from app.core.config import get_settings
from app.integrations.mcp_client import ALLOWED_MCP_ORIGINS
from app.observability.spans import trace_headers


async def _call(name, arguments, *, headers):
    settings = get_settings()
    url = urlsplit(settings.mcp_server_url)
    if (
        (url.scheme, url.hostname, url.port) not in ALLOWED_MCP_ORIGINS
        or url.username is not None or url.password is not None
        or url.query or url.fragment or url.path != "/mcp"
    ):
        raise ValueError("Invalid MCP origin")
    async with asyncio.timeout(settings.mcp_timeout_seconds):
        async with httpx2.AsyncClient(
            headers=trace_headers(headers),
            timeout=httpx2.Timeout(settings.mcp_http_timeout_seconds),
            follow_redirects=False, trust_env=False,
        ) as http_client:
            async with Client(streamable_http_client(
                settings.mcp_server_url, http_client=http_client,
            )) as client:
                result = await client.call_tool(name, arguments=arguments)
    payload = result.structured_content
    if payload is None:
        raw = "".join(
            item.text for item in result.content if getattr(item, "type", None) == "text"
        )
        payload = json.loads(raw)
    if not isinstance(payload, dict) or type(payload.get("ok")) is not bool:
        raise ValueError("Invalid private booking response")
    if result.is_error and payload["ok"]:
        raise ValueError("Inconsistent private booking response")
    return payload


async def get_confirmation_target(schedule_id, *, headers):
    return await _call("get_schedule", {"scheduleId": schedule_id},
                       headers=headers)


async def execute_confirmed_booking(arguments, *, headers):
    # 변경 요청은 자동 재시도하지 않는다.
    return await _call("execute_confirmed_booking", arguments, headers=headers)
