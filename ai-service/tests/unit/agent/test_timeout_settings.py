import pytest
from pydantic import ValidationError

from app.core.config import Settings


def make_settings(**kwargs):
    return Settings(
        _env_file=None,
        openai_api_key="test-key",
        openai_model="test-model",
        ai_authz_key="test-key",
        embedding_model="test-embedding",
        **kwargs,
    )


@pytest.mark.parametrize("field,default", [
    ("agent_timeout_seconds", 120),
    ("llm_timeout_seconds", 60),
    ("embedding_timeout_seconds", 30),
    ("mcp_timeout_seconds", 30),
    ("mcp_http_timeout_seconds", 25),
])
def test_timeout_defaults(monkeypatch, field, default):
    monkeypatch.delenv(field.upper(), raising=False)
    monkeypatch.delenv(field, raising=False)
    assert getattr(make_settings(), field) == default


@pytest.mark.parametrize("field", [
    "agent_timeout_seconds", "llm_timeout_seconds", "embedding_timeout_seconds",
    "mcp_timeout_seconds", "mcp_http_timeout_seconds",
])
def test_timeouts_cannot_be_disabled(field):
    with pytest.raises(ValidationError):
        make_settings(**{field: 0})


def test_mcp_timeout_environment_override(monkeypatch):
    monkeypatch.setenv("MCP_TIMEOUT_SECONDS", "40")
    monkeypatch.setenv("MCP_HTTP_TIMEOUT_SECONDS", "35")
    settings = make_settings()
    assert settings.mcp_timeout_seconds == 40
    assert settings.mcp_http_timeout_seconds == 35
