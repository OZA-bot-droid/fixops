"""Avoid raw exception payloads and HTTP request targets in server logs."""
import logging


class SafeServerErrorFilter(logging.Filter):
    def filter(self, record: logging.LogRecord) -> bool:
        if record.exc_info:
            error_type = record.exc_info[0]
            record.msg = "Server execution failed: error_type=%s"
            record.args = (error_type.__name__ if error_type else "Unknown",)
            record.exc_info = None
            record.exc_text = None
            record.stack_info = None
        return True


class SafeAccessFilter(logging.Filter):
    def filter(self, record: logging.LogRecord) -> bool:
        # Uvicorn's AccessFormatter expects the original five-argument shape.
        if not isinstance(record.args, tuple) or len(record.args) != 5:
            return False
        _, method, _, version, status = record.args
        if method not in {"GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "CONNECT", "TRACE"}:
            method = "OTHER"
        if version not in {"1.0", "1.1", "2", "3"}:
            version = "unknown"
        if type(status) is not int:
            return False
        record.args = ("[client]", method, "[path]", version, status)
        return True


def configure_safe_logging() -> None:
    # HTTP client INFO/DEBUG messages can contain query strings or request data.
    for name in ("httpx", "httpx2", "httpcore", "httpcore2", "openai"):
        logging.getLogger(name).setLevel(logging.WARNING)
    for name, filter_type in (
        ("uvicorn.error", SafeServerErrorFilter),
        ("uvicorn.access", SafeAccessFilter),
    ):
        logger = logging.getLogger(name)
        if not any(isinstance(item, filter_type) for item in logger.filters):
            logger.addFilter(filter_type())
