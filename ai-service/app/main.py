from contextlib import asynccontextmanager

from fastapi import FastAPI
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
from app.api.routes.chat import router as chat_router
from app.api.routes.conversations import router as conversations_router
from app.api.routes.documents import router as document_router
from app.core.exceptions import (
    AIProviderUnavailableError,
    MCPConnectionError,
)
from app.db.connection import close_database_pool, open_database_pool
from app.observability.telemetry import (
    configure_telemetry,
    shutdown_telemetry,
)

@asynccontextmanager
async def lifespan(app: FastAPI):
    """FastAPI의 시작 및 종료 생명주기"""

    # 시작: PostgreSQL Connection Pool 생성
    await run_in_threadpool(open_database_pool)

    try:
        yield
    finally:
        try:
            # 종료: PostgreSQL Connection Pool 정리
            await run_in_threadpool(close_database_pool)
        finally:
            await run_in_threadpool(shutdown_telemetry)

app = FastAPI(
    title="FixOps AI",
    version="0.1.0",
    lifespan=lifespan,
)
configure_telemetry(app)

# include_router : 다른 모듈에 정의된 API를 애플리케이션에 등록
app.include_router(chat_router)
app.include_router(document_router)
app.include_router(conversations_router)

# add_exception_handler : 특정 오류가 발생했을 때 사용할 처리 함수를 등록하는 메서드
app.add_exception_handler(AIProviderUnavailableError, ai_provider_exception_handler)
app.add_exception_handler(MCPConnectionError, mcp_connection_exception_handler)
app.add_exception_handler(PoolTimeout, database_pool_exception_handler)
app.add_exception_handler(StarletteHTTPException, http_exception_handler)
app.add_exception_handler(RequestValidationError, validation_exception_handler)
app.add_exception_handler(Exception, unexpected_exception_handler)


@app.get("/health")
def health():
    return {"status": "UP", "service": "ai-service"}
