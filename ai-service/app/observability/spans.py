"""민감 정보를 제외한 Application Span 생성 및 W3C Trace Context 전파를 담당"""
from contextlib import contextmanager

from opentelemetry import trace
from opentelemetry.trace import SpanKind, Status, StatusCode
from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator

tracer = trace.get_tracer("fixops.ai")


@contextmanager
def operation_span(name: str, *, kind: SpanKind = SpanKind.INTERNAL):
    """작업 단위의 Span을 생성하고 예외 발생 시 상세 정보 없이 ERROR 상태를 기록"""

    # Exception 메시지에는 외부 서비스의 응답이나 민감 정보가 포함될 수 있음
    with tracer.start_as_current_span(
        name, kind=kind, record_exception=False, set_status_on_exception=False,
    ) as span:
        try:
            yield span
        except BaseException:
            span.set_status(Status(StatusCode.ERROR))
            raise


def trace_headers(headers: dict) -> dict:
    """기존 Trace Context 관련 Header를 제거하고 현재 W3C Trace Context를 주입한다."""

    result = {
        key: value
        for key, value in headers.items()
        if key.lower() not in ("traceparent", "tracestate", "baggage")
    }

    TraceContextTextMapPropagator().inject(result)
    return result
