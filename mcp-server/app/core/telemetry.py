"""민감 정보를 제외한 MCP Server의 OpenTelemetry 설정 및 Trace Context 전파를 담당"""
from contextlib import contextmanager

from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry import trace
from opentelemetry.trace import SpanKind, Status, StatusCode
from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator

from app.core.config import get_settings

tracer = trace.get_tracer("fixops.mcp")
propagator = TraceContextTextMapPropagator()


def configure_telemetry():
    """OpenTelemetry의 TracerProvider와 OTLPSpanExporter를 설정"""

    settings = get_settings()

    # OpenTelemetry가 비활성화된 경우 초기화하지 않는다.
    if not settings.otel_enabled:
        return None

    # MCP Server를 식별할 수 있도록 Resource 정보를 설정
    provider = TracerProvider(
        resource=Resource.create({
            "service.name": "fixops-mcp"
        })
    )

    # 생성된 Span을 Batch 단위로 외부 수집기에 전송
    provider.add_span_processor(BatchSpanProcessor(OTLPSpanExporter(
        endpoint=settings.otel_exporter_otlp_traces_endpoint,
        timeout=3,
    )))

    trace.set_tracer_provider(provider)
    return provider


@contextmanager
def operation_span(
    name,
    *,
    kind=SpanKind.INTERNAL,
    incoming=None
):
    """작업 단위의 Span을 생성하고 전달받은 Trace Context를 연결"""

    context = None if incoming is None else propagator.extract(
        {key.lower(): value for key, value in incoming.items()}
    )

    # Exception의 상세 정보가 Span에 기록되지 않도록 설정
    with tracer.start_as_current_span(
        name, context=context, kind=kind,
        record_exception=False, set_status_on_exception=False,
    ) as span:
        try:
            yield span
        except BaseException:
            # 예외 상세 정보 대신 ERROR 상태만 기록
            span.set_status(Status(StatusCode.ERROR))
            raise


def trace_headers(headers):
    """기존 Trace 관련 HTTP Header를 제거하고 현재 W3C Trace Context를 주입"""

    result = {
        key: value
        for key, value in (headers or {}).items()
        if key.lower() not in ("traceparent", "tracestate", "baggage")
    }

    propagator.inject(result)
    return result


def trace_metadata(metadata):
    """gRPC Metadata에 현재 Trace Context를 주입하여 서비스 간 실행 추적을 연결"""

    result = tuple(
        (key, value)
        for key, value in metadata
        if key.lower() not in ("traceparent", "tracestate", "baggage")
    )

    return result + tuple(trace_headers({}).items())
