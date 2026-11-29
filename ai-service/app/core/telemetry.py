"""FixOps AI OpenTelemetry 설정."""

import os

from fastapi import FastAPI
from opentelemetry import trace
from opentelemetry.exporter.otlp.proto.http.trace_exporter import (
    OTLPSpanExporter,
)
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor


_tracer_provider: TracerProvider | None = None


def configure_telemetry(app: FastAPI) -> None:
    """환경변수에 따라 FastAPI와 Trace exporter 설정."""
    global _tracer_provider

    enabled = os.getenv(
        "OTEL_ENABLED", "false"
    ).lower() == "true"

    if not enabled:
        return

    if _tracer_provider is not None:
        raise RuntimeError("Telemetry already configured")

    resource = Resource.create({
        "service.name": "fixops-ai",
        "service.version": "0.1.0",
    })

    provider = TracerProvider(resource=resource)

    endpoint = os.getenv(
        "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT",
        "http://localhost:4318/v1/traces",
    )

    exporter = OTLPSpanExporter(
        endpoint=endpoint,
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
        excluded_urls=r".*/health(?:\?.*)?$",
    )


def shutdown_telemetry() -> None:
    """종료할 때 남은 Span 전송 및 자원 해제."""
    if _tracer_provider is not None:
        _tracer_provider.shutdown()
