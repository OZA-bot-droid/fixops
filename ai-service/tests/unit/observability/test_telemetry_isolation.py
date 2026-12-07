"""Verify that disabled telemetry does not initialize external exporters."""
from types import SimpleNamespace
from unittest.mock import Mock

from fastapi import FastAPI

from app.core.config import TelemetrySettings
from app.observability import telemetry


def test_pytest_disables_telemetry_by_default():
    assert TelemetrySettings().otel_enabled is False


def test_disabled_telemetry_does_not_create_exporter(monkeypatch):
    exporter = Mock()
    provider = Mock()
    instrument = Mock()
    monkeypatch.setattr(telemetry, "get_telemetry_settings",
                        lambda: SimpleNamespace(otel_enabled=False))
    monkeypatch.setattr(telemetry, "OTLPSpanExporter", exporter)
    monkeypatch.setattr(telemetry, "TracerProvider", provider)
    monkeypatch.setattr(telemetry.FastAPIInstrumentor, "instrument_app", instrument)
    telemetry.configure_telemetry(FastAPI())
    exporter.assert_not_called()
    provider.assert_not_called()
    instrument.assert_not_called()
