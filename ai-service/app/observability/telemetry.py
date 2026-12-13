"""FixOps AI OpenTelemetry 설정."""

from fastapi import FastAPI
from opentelemetry import trace
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor

from app.core.config import get_telemetry_settings
from app.observability.privacy_exporter import (
    PrivacySafeOTLPSpanExporter as OTLPSpanExporter,
)

_tracer_provider: TracerProvider | None = None


def configure_telemetry(app: FastAPI) -> None:
    """환경변수에 따라 FastAPI와 Trace exporter 설정."""
    global _tracer_provider

    settings = get_telemetry_settings()

    if not settings.otel_enabled:
        return

    if _tracer_provider is not None:
        raise RuntimeError("Telemetry already configured")

    resource = Resource.create({
        "service.name": "fixops-ai",
        "service.version": "0.1.0",
    })

    provider = TracerProvider(resource=resource)

    exporter = OTLPSpanExporter(
        endpoint=settings.otel_exporter_otlp_traces_endpoint,
        timeout=3,
    )

    provider.add_span_processor(
        BatchSpanProcessor(exporter)
    )

    trace.set_tracer_provider(provider)
    _tracer_provider = provider

    # FastAPI 요청 자동 계측
    # Health check는 불필요한 Trace 생성 방지
    FastAPIInstrumentor.instrument_app(
        app,
        tracer_provider=provider,
        excluded_urls=r".*/health(?:/live|/ready)?(?:\?.*)?$",
    )


def shutdown_telemetry() -> None:
    """종료할 때 남은 Span 전송 및 자원 해제."""
    if _tracer_provider is not None:
        _tracer_provider.shutdown()
