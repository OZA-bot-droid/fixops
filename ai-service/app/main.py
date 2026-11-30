from fastapi import FastAPI
from contextlib import asynccontextmanager
from starlette.concurrency import run_in_threadpool
from app.api.routes.chat import router
from app.core.exception_handlers import (
    ai_provider_exception_handler,
    mcp_connection_exception_handler,
)
from app.core.exceptions import AIProviderUnavailableError, MCPConnectionError

from app.api.routes.chat import router
from app.core.telemetry import configure_telemetry, shutdown_telemetry

@asynccontextmanager
async def lifespan(app: FastAPI):
    """FastAPI의 시작 및 종료 생명주기."""

    try:
        yield
    finally:
        await run_in_threadpool(shutdown_telemetry)

app = FastAPI(
    title="FixOps AI",
    version="0.1.0",
    lifespan=lifespan,
)
configure_telemetry(app)

# include_router : 다른 모듈에 정의된 API를 애플리케이션에 등록
app.include_router(router)
app.add_exception_handler(AIProviderUnavailableError, ai_provider_exception_handler)
app.add_exception_handler(MCPConnectionError, mcp_connection_exception_handler)


@app.get("/health")
def health():
    return {"status": "UP", "service": "ai-service"}
