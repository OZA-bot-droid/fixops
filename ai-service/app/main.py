from contextlib import asynccontextmanager

import logging
import psycopg

from fastapi import FastAPI
from fastapi.responses import JSONResponse
from fastapi.exceptions import RequestValidationError
from psycopg_pool import PoolTimeout
from starlette.concurrency import run_in_threadpool
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.api.exception_handlers import (
    ai_provider_exception_handler,
    database_pool_exception_handler,
    http_exception_handler,
    mcp_connection_exception_handler,
    unexpected_exception_handler,
    validation_exception_handler,
)
from app.api.dependencies.authorization import member_authorization_lifespan
from app.api.upload_protection import UploadProtectionMiddleware
from app.api.routes.conversations import router as conversations_router
from app.conversations.stream_sessions import detached_stream_tasks
from app.api.routes.booking_confirmations import router as booking_confirmations_router
from app.api.routes.documents import router as document_router
from app.core.safe_logging import configure_safe_logging
from app.api.routes.notification_verification import router as notification_verification_router
from app.core.exceptions import AIProviderUnavailableError, MCPConnectionError
from app.db.connection import close_database_pool, open_database_pool, get_database_pool
from app.observability.telemetry import configure_telemetry, shutdown_telemetry
from app.api.routes.notification_relay import router as notification_relay_router


# @asynccontextmanager : 비동기 Context Manager를 생성할 수 있게 해주는 데코레이터
@asynccontextmanager
async def lifespan(app: FastAPI):
    """FastAPI 시작 및 종료 시 공용 자원의 생명주기를 관리한다."""

    # 시작: PostgreSQL Connection Pool 생성
    # thread pool : 작업에 사용할 Thread들을 관리하는 구조
    await run_in_threadpool(open_database_pool)

    try:
        # Member Service와 통신할 클라이언트의 생명주기를 관리
        async with member_authorization_lifespan():

            # 값을 반환하면서 함수의 실행 상태를 유지하고 일시 중단,
            # 이후 다시 실행을 요청하면 중단했던 위치부터 실행
            # yield가 포함된 일반 함수를 Generator Function(제너레이터 함수)이라고 함
            # 함수가 완전히 종료되지 않고 실행 위치와 지역변수 등의 상태를 유지한다는 특징

            # 애플리케이션 실행
            try:
                yield
            finally:
                # DB Pool 및 Member Client가 닫히기 전에 분리된 요청을 정리한다.
                await detached_stream_tasks.shutdown()
    finally:
        try:
            # PostgreSQL Connection Pool 종료
            await run_in_threadpool(close_database_pool)

        finally:
            # OpenTelemetry 관련 자원을 정리
            await run_in_threadpool(shutdown_telemetry)

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s - %(message)s",
)
configure_safe_logging()

# FastAPI란? API와 비즈니스 로직을 구현한 비동기 웹 프레임워크
# FastAPI : 웹 API 애플리케이션을 생성하는 클래스
# FastAPI(...) : 생성자를 호출하여 객체 생성
# title : API 문서에 표시되는 이름
# version : 애플리케이션 버전 정보
# lifespan : 서비 시작 및 종료 시 실행할 함수

# FastAPI 애플리케이션 및 생명주기 설정
app = FastAPI(
    title="FixOps AI",
    version="0.1.0",
    lifespan=lifespan,
)

# PDF 업로드 요청 크기 및 동시 처리 제한
app.add_middleware(UploadProtectionMiddleware)

# OpenTelemetry 계측 설정
configure_telemetry(app)

# FastAPI로는 웹 서버가 자동으로 실행되지 않음,
# 실제로 HTTP 요청을 받아서 FastAPI 애플리케이션에 전달하는 ASGI 서버가 필요
# ASGI server로 Uvicorn 사용

# ASGI(Asynchronous Server Gateway Interface) : Python 웹 서버와 Python 애플리케이션이 서로 통신하기 위한 표준 규칙
# Uvicorn : ASGI 규격을 구현하여 실제 네트워크 요청을 처리하는 서버

# include_router : 다른 파일에 정의된 API 경로를 애플리케이션에 등록
# PDF 등록, 조회, 삭제 및 접근 권한 관리
app.include_router(document_router)

# 대화방 및 메시지 관리, AI 답변, SSE
app.include_router(conversations_router)
app.include_router(booking_confirmations_router)

# 알림 관련 검증 API 및 Outbox Relay
app.include_router(notification_verification_router)
app.include_router(notification_relay_router)

# add_exception_handler : 특정 오류가 발생했을 때 사용할 처리 함수를 등록하는 메서드
app.add_exception_handler(AIProviderUnavailableError, ai_provider_exception_handler)
app.add_exception_handler(MCPConnectionError, mcp_connection_exception_handler)
app.add_exception_handler(PoolTimeout, database_pool_exception_handler)
app.add_exception_handler(StarletteHTTPException, http_exception_handler)
app.add_exception_handler(RequestValidationError, validation_exception_handler)
app.add_exception_handler(Exception, unexpected_exception_handler)

# @app.get : GET 요청을 함수에 연결하는 데코레이터
@app.get("/health")
@app.get("/health/live")
def health():
    return {"status": "UP", "service": "ai-service"}


@app.get("/health/ready")
def readiness():
    try:
        with get_database_pool().connection(timeout=2) as connection:
            connection.execute("SET LOCAL statement_timeout = '2s'")
            connection.execute("SELECT 1").fetchone()
    except (psycopg.Error, PoolTimeout, RuntimeError):
        return JSONResponse(
            status_code=503,
            content={"status": "DOWN", "service": "ai-service", "database": "DOWN"},
        )
    return {"status": "UP", "service": "ai-service", "database": "UP"}
