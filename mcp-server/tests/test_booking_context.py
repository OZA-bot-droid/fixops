# Booking 인증 컨텍스트 테스트

from types import SimpleNamespace

import pytest

from app.core.booking_context import get_booking_context
from app.core.config import get_settings


KEY = "k" * 48


@pytest.fixture(autouse=True)
def settings_fixture(monkeypatch):

    monkeypatch.setenv("MCP_SERVICE_KEY", KEY)

    get_settings.cache_clear()

    yield

    get_settings.cache_clear()


def make_context(**overrides):

    headers = {
        "x-fixops-mcp-key": KEY,
        "authorization": "Bearer test-token",
        "x-organization-id": "1",
        "x-complex-id": "3",
    }

    headers.update(overrides)

    return SimpleNamespace(headers=headers)


def test_valid_booking_context():

    result = get_booking_context(make_context())

    assert result is not None
    assert result.bearer == "Bearer test-token"
    assert result.organization_id == 1
    assert result.complex_id == 3


def test_booking_context_without_complex():

    result = get_booking_context(
        make_context(**{"x-complex-id": ""}),
    )

    assert result is not None
    assert result.complex_id is None


@pytest.mark.parametrize(
    "header_name, value",
    [
        ("x-fixops-mcp-key", ""),
        ("x-fixops-mcp-key", "invalid"),
        ("x-fixops-mcp-key", "한글"),
        ("authorization", ""),
        ("authorization", "invalid-token"),
        ("authorization", "Bearer "),
        ("authorization", "Bearer invalid token"),
        ("x-organization-id", ""),
        ("x-organization-id", "0"),
        ("x-organization-id", "-1"),
        ("x-organization-id", "abc"),
        ("x-organization-id", str(2**63)),
        ("x-complex-id", "-1"),
        ("x-complex-id", "abc"),
    ],
)
def test_invalid_booking_context(header_name, value):

    ctx = make_context(**{header_name: value})

    assert get_booking_context(ctx) is None
