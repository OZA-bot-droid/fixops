"""MCP transport and response validation, independent of Agent tools."""
import asyncio
import json
import logging

import httpx2
from fastapi import HTTPException
from mcp import Client
from mcp.client.streamable_http import streamable_http_client

from app.core.config import get_settings

logger = logging.getLogger(__name__)

ERROR_CODES = {
    "INVALID_INPUT", "UNAUTHENTICATED", "ORG_ACCESS_DENIED",
    "RESOURCE_NOT_FOUND", "DEPENDENCY_UNAVAILABLE", "RATE_LIMITED",
}


def validate_payload(payload: object) -> dict:
    if not isinstance(payload, dict):
        raise ValueError("Invalid MCP response")
    if payload.get("ok") is True:
        if not isinstance(payload.get("data"), dict) or not isinstance(payload.get("meta"), dict):
            raise ValueError("Invalid MCP success response")
        return payload
    error = payload.get("error")
    if (payload.get("ok") is not False or not isinstance(error, dict)
            or not isinstance(error.get("code"), str)
            or error["code"] not in ERROR_CODES
            or type(error.get("retryable")) is not bool):
        raise ValueError("Invalid MCP error response")
    return {"ok": False, "error": {
        "code": error["code"], "retryable": error["retryable"],
    }}


async def invoke_tool(name: str, arguments: dict, *, headers: dict) -> dict:
    settings = get_settings()
    try:
        async with asyncio.timeout(12):
            async with httpx2.AsyncClient(
                headers=headers, timeout=httpx2.Timeout(8.0), follow_redirects=False,
            ) as http_client:
                async with Client(streamable_http_client(
                    settings.mcp_server_url, http_client=http_client,
                )) as client:
                    listed = await client.list_tools()
                    if name not in {item.name for item in listed.tools}:
                        raise ValueError("MCP tool not registered")
                    response = await client.call_tool(name, arguments=arguments)
        if response.is_error:
            raise ValueError("MCP execution error")
        payload = response.structured_content
        if payload is None:
            payload = json.loads("".join(
                item.text for item in response.content
                if getattr(item, "type", None) == "text"
            ))
        return validate_payload(payload)
    except Exception as exc:
        logger.warning("MCP invocation failed: %s (%s)", name, type(exc).__name__)
        raise HTTPException(status_code=503, detail="MCP data could not be verified") from exc
