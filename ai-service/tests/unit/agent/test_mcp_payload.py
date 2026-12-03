import pytest

from app.integrations.mcp_client import validate_payload


def test_business_error_preserves_code_and_retryability():
    assert validate_payload({"ok": False, "error": {
        "code": "RESOURCE_NOT_FOUND", "retryable": False,
        "message": "internal details",
    }}) == {"ok": False, "error": {
        "code": "RESOURCE_NOT_FOUND", "retryable": False,
    }}


@pytest.mark.parametrize("payload", [
    None, {}, {"ok": True}, {"ok": True, "data": {}, "meta": None},
    {"ok": False, "error": {"code": "UNKNOWN", "retryable": False}},
    {"ok": False, "error": {"code": "INVALID_INPUT", "retryable": "false"}},
])
def test_invalid_payload_rejected(payload):
    with pytest.raises(ValueError):
        validate_payload(payload)
