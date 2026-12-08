import asyncio
import logging
from dataclasses import dataclass
from contextlib import asynccontextmanager

import httpx
from opentelemetry.trace import SpanKind
from app.observability.spans import operation_span, trace_headers
from fastapi import HTTPException

from app.core.config import get_settings
from app.schemas.auth import VerifiedUserContext

logger = logging.getLogger(__name__)
_member_client: httpx.AsyncClient | None = None


@asynccontextmanager
async def member_authorization_lifespan():
    global _member_client
    async with httpx.AsyncClient(follow_redirects=False) as client:
        _member_client = client
        try:
            yield
        finally:
            _member_client = None


@asynccontextmanager
async def _authorization_client(timeout):
    if _member_client is not None:
        yield _member_client
    else:
        async with httpx.AsyncClient(timeout=timeout, follow_redirects=False) as client:
            yield client


# @dataclass(frozen=True) : 생성한 객체의 필드를 나중에 임의로 변경하지 못하도록 하는 역할
@dataclass(frozen=True)
class DocumentAccessScope:
    member_id: int
    organization_id: int
    complex_id: int | None


async def _request_member_authorization(
    *,
    access_token: str,
    organization_id: int,
    complex_id: int | None,
) -> httpx.Response:
    """Member Service에 권한 검증을 요청한다.

    인증 실패는 재시도하지 않고,
    일시적인 서비스 장애만 제한적으로 재시도한다.
    """

    settings = get_settings()

    url = (
        settings.member_service_url.rstrip("/")
        + "/internal/authorization/check"
    )

    max_attempts = (
        settings.member_auth_max_retries + 1
    )

    timeout = httpx.Timeout(
        settings.member_auth_timeout_seconds
    )

    async with _authorization_client(timeout) as client:
        for attempt in range(max_attempts):
            try:
                request = httpx.Request(
                    "POST", url,
                    headers={
                        "Authorization": (
                            f"Bearer {access_token}"
                        ),
                        "X-FixOps-Service": "ai",
                        "X-FixOps-Service-Key": (
                            settings.ai_authz_key
                        ),
                    },
                    json={
                        "organizationId": organization_id,
                        "complexId": complex_id,
                        "locationId": None,
                    },
                )
                request.extensions["timeout"] = timeout.as_dict()
                try:
                    with operation_span("member.authorization", kind=SpanKind.CLIENT) as span:
                        request.headers.update(trace_headers({}))
                        response = await client.send(request, follow_redirects=False)
                        span.set_attribute("http.response.status_code", response.status_code)
                finally:
                    client.cookies.clear()

            except httpx.RequestError as exc:
                if attempt == max_attempts - 1:
                    raise HTTPException(
                        status_code=503,
                        detail="Authorization unavailable",
                    ) from exc

                logger.warning(
                    "[MEMBER AUTH] Request failed; retrying"
                )

            else:
                if response.status_code not in (
                    502, 503, 504
                ):
                    return response

                if attempt == max_attempts - 1:
                    return response

                logger.warning(
                    "[MEMBER AUTH] Temporary failure: %s",
                    response.status_code,
                )

            # 일시적 장애만 기존 횟수 내에서 지수 백오프로 재시도한다.
            await asyncio.sleep(0.2 * (2 ** attempt))

    # 정상적인 코드 흐름에서는 도달하지 않음
    raise HTTPException(
        status_code=503,
        detail="Authorization unavailable",
    )


async def authorize_document_access(
    *,
    user: VerifiedUserContext,  # JWT에서 검증한 현재 사용자 정보
    complex_id: int | None,     # 접근하려는 단지 ID
    access_token: str,          # Member Service가 사용자를 인증할 JWT
) -> DocumentAccessScope:

    # 내부 서비스 주소와 인증 키 조회를 위한 환경변수 값 조회
    settings = get_settings()
    if complex_id is not None and (
        isinstance(complex_id, bool)
        or not isinstance(complex_id, int)
        or complex_id <= 0
    ):
        raise HTTPException(
            status_code=422,
            detail="Invalid complex",
        )

    # 현재 RAG 요청에는 USER의 locationId가 없음
    if user.role not in ("ADMIN", "TECHNICIAN"):
        raise HTTPException(
            status_code=403,
            detail="Complex access denied",
        )

    # 내부 인증 키가 없으면 권한 검증을 우회하지 않음
    if len(settings.ai_authz_key.encode("utf-8")) < 43:
        raise HTTPException(
            status_code=503,
            detail="Complex authorization unavailable",
        )

    # Member Service의 권한 확인 API 호출
    response = await _request_member_authorization(
        access_token=access_token,
        organization_id=user.organization_id,
        complex_id=complex_id,
    )


    if response.status_code == 401:
        raise HTTPException(
            status_code=401,
            detail="Authentication required",
        )

    if response.status_code == 403:
        raise HTTPException(
            status_code=403,
            detail="Rag access denied",
        )

    if response.status_code != 200:
        raise HTTPException(
            status_code=503,
            detail="Authorization unavailable",
        )

    try:
        result = response.json()
        data = result["data"]

        if (
            type(data["allowed"]) is not bool
            or type(data["memberId"]) is not int
            or type(data["organizationId"]) is not int
            or not isinstance(data["role"], str)
        ):
            raise ValueError("Invalid authorization response types")

        # 권한 확인 결과
        allowed = data["allowed"] is True
        same_member = data["memberId"] == user.member_id
        same_org = data["organizationId"] == user.organization_id
        same_role = data["role"] == user.role

    except (ValueError, KeyError, TypeError):
        raise HTTPException(
            status_code=503,
            detail="Invalid authorization response",
        )

    if not (allowed and same_member and same_org and same_role):
        raise HTTPException(
            status_code=403,
            detail="Rag access denied",
        )

    # 검증 성공 후에만 접근 범위 객체 생성
    return DocumentAccessScope(
        member_id=user.member_id,
        organization_id=user.organization_id,
        complex_id=complex_id,
    )
