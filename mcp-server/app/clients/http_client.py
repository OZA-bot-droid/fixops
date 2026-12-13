import asyncio
from contextlib import asynccontextmanager
from http.cookiejar import CookieJar, DefaultCookiePolicy
from typing import Any

import httpx
from opentelemetry.trace import SpanKind

from app.core.config import get_settings
from app.core.telemetry import operation_span, trace_headers


# Java REST API 호출 공통 기능 담당
class FixOpsHTTPClient:
    # client를 의존성 주입(Dependency Injection) 받음
    def __init__(self, client: httpx.AsyncClient) -> None:
        self.client = client

    async def get(
        self,
        path: str,
        headers: dict[str, str] | None = None,
        *,
        params: dict | None = None,
    ) -> Any:

        # 주입받은 AsyncClient로 GET 요청 전송
        with operation_span("domain.http.get", kind=SpanKind.CLIENT) as span:
            
            response = await self.client.get(
                path, headers=trace_headers(headers), params=params,
            )
            span.set_attribute("http.response.status_code", response.status_code)

            response.raise_for_status()

            if response.status_code != 200:
                raise ValueError("Unexpected GET response status")

            return response.json()


def create_http_client(
    # 호출할 서비스의 기본 주소
    base_url: str,

    # httpx.AsyncBaseTransport 비동기 HTTP 전송 구현의 기본 클래스
    transport: httpx.AsyncBaseTransport | None = None,
    *,
    timeout: float | httpx.Timeout | None = None,
) -> httpx.AsyncClient:
    settings = get_settings()

    return httpx.AsyncClient(
        base_url=base_url,
        timeout=(
            settings.http_timeout
            if timeout is None
            else timeout
        ),
        follow_redirects=False,
        trust_env=False,
        cookies=CookieJar(policy=RejectCookies()),
        transport=transport,
    )


async def get_with_retry(
    client: FixOpsHTTPClient,
    path: str,
    *,
    headers: dict,
    params: dict,
) -> Any:
    """일시적인 장애에 대해 읽기 전용 GET 요청을 재시도"""

    max_attempts = 2
    initial_delay = 0.1

    for attempt in range(max_attempts):
        try:
            return await client.get(
                path,
                headers=headers,
                params=params
            )

        except (httpx.ConnectError, httpx.ConnectTimeout, httpx.ReadTimeout):
            if attempt == max_attempts-1:
                raise
        except httpx.HTTPStatusError as exc:
            if attempt == max_attempts-1 or exc.response.status_code not in (502, 503, 504):
                raise

        # 지수 백오프
        await asyncio.sleep(initial_delay * (2 ** attempt))

    raise RuntimeError("Unreachable retry state")


class RejectCookies(DefaultCookiePolicy):
    def set_ok(self, cookie, request):
        return False

    def return_ok(self, cookie, request):
        return False


@asynccontextmanager
async def inventory_client_lifespan(transport=None):
    settings = get_settings()

    async with httpx.AsyncClient(
        base_url=settings.inventory_service_url,
        timeout=settings.inventory_timeout_seconds,
        follow_redirects=False,
        trust_env=False,
        cookies=CookieJar(policy=RejectCookies()),
        transport=transport,
        limits=httpx.Limits(
            max_connections=20,
            max_keepalive_connections=10,
        ),
    ) as client:
        yield client


@asynccontextmanager
async def inventory_client_for_context(ctx):

    request_context = getattr(ctx, "request_context", None)
    state = getattr(request_context, "lifespan_context", None)

    if isinstance(state, dict) and isinstance(state.get("inventory_client"), httpx.AsyncClient):
        yield state["inventory_client"]

    else:
        settings = get_settings()

        async with create_http_client(
            settings.inventory_service_url,
            timeout=settings.inventory_timeout_seconds
        ) as client:
            yield client
