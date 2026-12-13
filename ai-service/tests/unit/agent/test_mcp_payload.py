import pytest

from app.integrations.mcp_client import validate_payload


def test_business_error_preserves_code_and_retryability():
    assert validate_payload({
        "ok": False, "toolName": "get_asset_info", "traceId": "fixture",
        "error": {
            "code": "RESOURCE_NOT_FOUND", "retryable": False,
            "message": "internal details",
        },
    }) == {
        "ok": False, "toolName": "get_asset_info", "traceId": "fixture",
        "error": {"code": "RESOURCE_NOT_FOUND", "retryable": False},
    }


@pytest.mark.parametrize("payload", [
    None, {}, {"ok": True}, {"ok": True, "data": {}, "meta": None},
    {"ok": False, "error": {"code": "UNKNOWN", "retryable": False}},
    {"ok": False, "error": {"code": "INVALID_INPUT", "retryable": "false"}},
])
def test_invalid_payload_rejected(payload):
    with pytest.raises(ValueError):
        validate_payload(payload)


@pytest.mark.asyncio
async def test_unapproved_tool_rejected_before_settings_or_transport(monkeypatch):
    from unittest.mock import Mock

    from fastapi import HTTPException

    from app.integrations import mcp_client
    settings = Mock(side_effect=AssertionError("must not initialize settings"))
    monkeypatch.setattr(mcp_client, "get_settings", settings)
    with pytest.raises(HTTPException) as exc:
        await mcp_client.invoke_tool("delete_asset", {}, headers={})
    assert exc.value.status_code == 403
    settings.assert_not_called()


def test_allowlist_preserves_enabled_read_tools_only():
    from app.integrations.mcp_client import ALLOWED_ASSET_TOOLS, ALLOWED_INVENTORY_TOOLS
    assert ALLOWED_INVENTORY_TOOLS == frozenset({
        "get_part_stock", "get_low_stock_parts", "search_parts",
    })
    assert ALLOWED_ASSET_TOOLS == frozenset({
        "get_asset_info", "search_assets",
    })
