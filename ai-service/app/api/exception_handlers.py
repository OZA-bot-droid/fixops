import logging
from datetime import UTC, datetime
from uuid import uuid4

from fastapi import Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from psycopg_pool import PoolTimeout
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.core.exceptions import AIProviderUnavailableError, MCPConnectionError
from app.schemas.error import ErrorDetail, ErrorResponse

logger = logging.getLogger(__name__)

# JSON 응답 생성 공통 함수 추출(Extract Function)
def build_error_response(
    code: str,
    message: str,
    status_code: int,
) -> JSONResponse:

    response = ErrorResponse(
        error=ErrorDetail(
            code=code,
            message=message,
        ),
        # 현재 UTC 시간 생성
        timestamp=datetime.now(UTC),
        # 임시 오류 추적용 랜덤 UUID 생성
        traceId=str(uuid4()),
    )

    return JSONResponse(
        status_code=status_code,
        # Pydantic 객체를 딕셔너리로 변환
        content=response.model_dump(
            # 값을 JSON에 적합한 형태로 전환
            mode="json",
            # trace_id 대신 Field에서 선언된 별칭(alias) 사용
            by_alias=True,
        ),
    )


# JSONResponse : HTTP 응답 본문을 JSON 형태로 만들어 반환할 수 있는 Starlette/FastAPI의 응답 클래스
async def ai_provider_exception_handler(
    request: Request,
    exc: AIProviderUnavailableError
) -> JSONResponse:

    return build_error_response(
        code="AI_PROVIDER_UNAVAILABLE",
        message="AI 서비스를 일시적으로 사용할 수 없습니다.",
        status_code=503,
    )


async def mcp_connection_exception_handler(
    request: Request,
    exc: MCPConnectionError
) -> JSONResponse:

    return build_error_response(
        code="MCP_CONNECTION_UNAVAILABLE",
        message="MCP 서비스를 일시적으로 사용할 수 없습니다.",
        status_code=503,
    )

async def database_pool_exception_handler(
    request: Request,
    exc: PoolTimeout,
) -> JSONResponse:
    return build_error_response(
        code="DATABASE_POOL_UNAVAILABLE",
        message="데이터베이스 연결이 일시적으로 부족합니다.",
        status_code=503,
    )

HTTP_ERROR_CODES = {
    400: "INVALID_INPUT",
    401: "UNAUTHENTICATED",
    403: "ORG_ACCESS_DENIED",
    404: "RESOURCE_NOT_FOUND",
    409: "INVALID_STATE_TRANSITION",
    413: "PAYLOAD_TOO_LARGE",
    422: "INVALID_INPUT",
    429: "RATE_LIMITED",
    503: "DEPENDENCY_UNAVAILABLE",
    504: "DEPENDENCY_UNAVAILABLE",
}

HTTP_ERROR_MESSAGES = {
    400: "요청 내용을 확인해 주세요.",
    401: "로그인이 필요하거나 인증이 만료되었습니다.",
    403: "요청한 기능에 접근할 권한이 없습니다.",
    404: "요청한 리소스를 찾을 수 없습니다.",
    409: "상태가 변경되었습니다. 다시 확인해 주세요.",
    413: "허용된 파일 크기를 초과했습니다.",
    422: "입력값을 확인해 주세요.",
    429: "요청이 너무 많습니다.",
    503: "연결된 서비스를 일시적으로 사용할 수 없습니다.",
    504: "요청 처리 시간이 초과되었습니다.",
}


async def http_exception_handler(
    request: Request,
    exc: StarletteHTTPException,
) -> JSONResponse:
    """HTTP 오류를 FixOps 공통 JSON으로 변환한다."""

    status_code = exc.status_code

    response = build_error_response(
        code=HTTP_ERROR_CODES.get(
            status_code,
            "REQUEST_FAILED",
        ),
        message=HTTP_ERROR_MESSAGES.get(
            status_code,
            "요청을 처리하지 못했습니다.",
        ),
        status_code=status_code,
    )

    # 기존 HTTPException의 인증·재시도 헤더 보존
    for name, value in (exc.headers or {}).items():
        response.headers[name] = value

    if status_code == 401:
        response.headers.setdefault(
            "WWW-Authenticate",
            "Bearer",
        )

    response.headers["Cache-Control"] = "no-store"

    return response


async def validation_exception_handler(
    request: Request,
    exc: RequestValidationError,
) -> JSONResponse:
    """FastAPI/Pydantic 요청 검증 오류 처리."""
    if request.url.path.startswith(
        "/internal/notifications/documents/"
    ):
        logger.warning(
            "[AI API] Validation failed: path=%s errors=%s",
            request.url.path,
            [
                {
                    "loc": error.get("loc"),
                    "type": error.get("type"),
                }
                for error in exc.errors()
            ],
        )
    response = build_error_response(
        code="INVALID_INPUT",
        message="요청 입력값을 확인해 주세요.",
        status_code=422,
    )
    response.headers["Cache-Control"] = "no-store"
    return response
    

async def unexpected_exception_handler(
    request: Request,
    exc: Exception,
) -> JSONResponse:
    """처리하지 못한 서버 오류를 안전한 응답으로 변환."""

    logger.error("[AI API] Unhandled exception: error_type=%s", type(exc).__name__)

    response = build_error_response(
        code="INTERNAL_ERROR",
        message="서버에서 오류가 발생했습니다.",
        status_code=500,
    )
    response.headers["Cache-Control"] = "no-store"
    return response
