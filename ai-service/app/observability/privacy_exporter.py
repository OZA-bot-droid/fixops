"""OpenTelemetry가 자동 수집한 추적 정보에서 민감 정보를 제거한 후 외부로 전송"""
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.sdk.trace import ReadableSpan
from opentelemetry.trace import Status

# HTTP 자동 계측 과정에서 URL, 쿼리 문자열, 헤더, 예외 이벤트 등의 민감 정보가 수집될 수 있다.
# FixOps의 장애 분석에 필요한 속성만 외부로 전송하도록 허용
_HTTP_FIELDS = {
    "http.method",
    "http.request.method",
    "http.route",
    "http.status_code",
    "http.response.status_code",
    "http.scheme",
    "url.scheme",
    "network.protocol.version",
    "http.flavor",
    "asgi.event.type",
}

# 추적 정보에 기록할 수 있는 표준 HTTP 메서드 목록
_METHODS = {
    "GET",
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
    "HEAD",
    "OPTIONS",
    "TRACE",
    "CONNECT"
}


def sanitize_http_span(span: ReadableSpan) -> ReadableSpan:
    """자동 계측으로 생성된 Span에서 민감 정보를 제거하고 허용된 추적 정보만 반환"""

    scope = span.instrumentation_scope

    # OpenTelemetry 자동 계측으로 생성된 Span만 정제
    # 직접 생성한 Span은 기존 상태를 유지
    if scope is None or not scope.name.startswith("opentelemetry.instrumentation."):
        return span

    # 허용 목록에 포함된 속성만 추출
    attributes = {
        key: value
        for key, value in (span.attributes or {}).items()
        if key in _HTTP_FIELDS
    }

    method = attributes.get("http.request.method", attributes.get("http.method"))
    method = method if method in _METHODS else "HTTP"
    route = attributes.get("http.route")

    # FastAPI에서 일치하는 라우트의 경로 템플릿을 사용
    # 일치하는 라우트가 없는 경우 실제 요청 경로가 Span 이름에 포함되지 않도록 처리
    # 내부 ASGI Span은 이벤트 유형을 이름에 유지
    event = attributes.get("asgi.event.type")
    if route:
        name = f"{method} {route}"
    elif event in (
        "http.request",
        "http.response.start",
        "http.response.body",
        "http.disconnect"
    ):
        name = f"ASGI {event}"
    else:
        name = method

    # 기존 추적 관계와 실행 시간은 유지하고, 허용된 속성과 상태 코드만 포함하는 새로운 Span을 생성
    return ReadableSpan(
        name=name,
        context=span.context,
        parent=span.parent,
        resource=span.resource,
        attributes=attributes,
        kind=span.kind,
        status=Status(span.status.status_code),
        start_time=span.start_time,
        end_time=span.end_time,
        instrumentation_scope=scope,
    )


class PrivacySafeOTLPSpanExporter(OTLPSpanExporter):
    """자동 계측 Span의 민감 정보를 제거한 후 외부 수집기로 전송하는 Exporter"""

    def export(self, spans):
        """전송할 Span을 정제한 후 부모 클래스의 export 메서드로 전달한다."""
        
        return super().export([sanitize_http_span(span) for span in spans])
