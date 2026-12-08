"""Keep automatic HTTP instrumentation free of request and exception content."""
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.sdk.trace import ReadableSpan
from opentelemetry.trace import Status

# HTTP instrumentation can collect raw URLs, query strings, headers and
# exception events. Export only the diagnostic fields needed by FixOps.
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

    scope = span.instrumentation_scope
    if scope is None or not scope.name.startswith("opentelemetry.instrumentation."):
        return span

    attributes = {
        key: value
        for key, value in (span.attributes or {}).items()
        if key in _HTTP_FIELDS
    }
    method = attributes.get("http.request.method", attributes.get("http.method"))
    method = method if method in _METHODS else "HTTP"
    route = attributes.get("http.route")

    # Matched FastAPI routes are templates; an unmatched raw path must not
    # appear in the span name. Internal ASGI spans keep their event type.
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
    """Sanitize automatic spans before they leave the Python process."""

    def export(self, spans):
        return super().export([sanitize_http_span(span) for span in spans])
