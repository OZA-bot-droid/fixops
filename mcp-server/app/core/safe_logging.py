"""서버 로그에 예외 상세 정보 및 HTTP 요청의 민감 정보가 노출되는 것을 방지"""
import logging


class SafeServerErrorFilter(logging.Filter):
    """서버 오류 로그에서 Exception 상세 정보와 Stack Trace를 제거하는 Filter"""

    def filter(self, record: logging.LogRecord) -> bool:
        """Exception 상세 정보 대신 예외 클래스의 이름만 로그에 기록하도록 변경"""

        if record.exc_info:
            error_type = record.exc_info[0]
            record.msg = "Server execution failed: error_type=%s"
            record.args = (error_type.__name__ if error_type else "Unknown",)
            record.exc_info = None
            record.exc_text = None
            record.stack_info = None

        return True


class SafeAccessFilter(logging.Filter):
    """HTTP Access Log에서 클라이언트 주소와 요청 경로를 마스킹하는 Filter"""

    def filter(self, record: logging.LogRecord) -> bool:
        """Access Log의 인자 형식을 검증하고 민감 정보를 제거"""

        # Uvicorn의 AccessFormatter는 기존 5개의 인자 형식을 요구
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
    """외부 라이브러리의 Log Level을 제한하고 서버 로그 보호 Filter를 등록"""

    # HTTP Client의 INFO 및 DEBUG 로그에는 Query String이나 요청 데이터가 포함될 수 있으므로 WARNING 이상만 기록
    for name in ("httpx", "httpx2", "httpcore", "httpcore2", "openai"):
        logging.getLogger(name).setLevel(logging.WARNING)

    # 서버 오류 로그와 HTTP Access Log에 각각의 보호 Filter를 등록
    for name, filter_type in (
        ("uvicorn.error", SafeServerErrorFilter),
        ("uvicorn.access", SafeAccessFilter),
    ):
        logger = logging.getLogger(name)

        # 동일한 Filter가 중복으로 등록되는 것을 방지
        if not any(isinstance(item, filter_type) for item in logger.filters):
            logger.addFilter(filter_type())
