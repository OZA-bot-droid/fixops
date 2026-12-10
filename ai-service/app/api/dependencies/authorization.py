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

    async with httpx.AsyncClient(
            follow_redirects=False,
            trust_env=False,
    ) as client:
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
        async with httpx.AsyncClient(
            timeout=timeout,
            follow_redirects=False,
            trust_env=False,
        ) as client:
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
    permission_code: str | None = None,
    document_scope: bool = False,
    inventory_read: bool = False,
    asset_read: bool = False,
    workorder_admin_read: bool = False,
    workorder_my_read: bool = False,
) -> httpx.Response:
    """Member Service에 권한 검증을 요청한다.

    인증 실패는 재시도하지 않고,
    일시적인 서비스 장애만 제한적으로 재시도한다.
    """

    settings = get_settings()

    url = (
        settings.member_service_url.rstrip("/")
        + ("/internal/authorization/workorder-operation/check" if workorder_admin_read or workorder_my_read
           else "/internal/authorization/asset-operation/check" if asset_read
           else "/internal/authorization/inventory-operation/check" if inventory_read
           else "/internal/authorization/ai-document/check" if document_scope
           else "/internal/authorization/permissions/check" if permission_code is not None
           else "/internal/authorization/check")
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
                        **({"operation": "WORKORDER_ADMIN_READ"} if workorder_admin_read
                           else {"operation": "WORKORDER_READ"} if workorder_my_read
                           else {"operation": "ASSET_READ"} if asset_read
                           else {"operation": "PART_READ"} if inventory_read
                           else {"permissionCode": permission_code} if document_scope
                           else {"permissionCodes": [permission_code]} if permission_code is not None
                           else {"locationId": None}),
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


async def authorize_household_chat(*, user: VerifiedUserContext, complex_id: int | None,
                                  access_token: str) -> None:
    """Live Member check for household chat only; never grants RAG or inventory."""
    if (user.account_type != "HOUSEHOLD" or user.role != "USER"
            or user.occupancy_version <= 0 or type(complex_id) is not int or complex_id <= 0):
        raise HTTPException(status_code=403, detail="Household chat access denied")
    if len(get_settings().ai_authz_key.encode("utf-8")) < 43:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    response = await _request_member_authorization(
        access_token=access_token, organization_id=user.organization_id, complex_id=complex_id,
    )
    if response.status_code in (401, 403):
        raise HTTPException(status_code=response.status_code, detail="Household chat access denied")
    if response.status_code != 200:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    try:
        result = response.json()
        data = result["data"]
        if (not isinstance(data, dict) or type(result["success"]) is not bool
                or type(data["allowed"]) is not bool
                or any(type(data[k]) is not int for k in
                       ("memberId", "organizationId", "complexId", "occupancyVersion", "membershipId"))):
            raise ValueError("Invalid response types")
    except (ValueError, KeyError, TypeError, IndexError):
        raise HTTPException(status_code=503, detail="Invalid authorization response")
    if not (result["success"] and data["allowed"] and data["membershipId"] > 0
            and data["memberId"] == user.member_id
            and data["organizationId"] == user.organization_id
            and data["complexId"] == complex_id
            and data["occupancyVersion"] == user.occupancy_version
            and data.get("accountType") == "HOUSEHOLD"
            and data.get("organizationKind") == "BUILDING" and data.get("role") == "USER"):
        raise HTTPException(status_code=403, detail="Household chat access denied")


async def authorize_admin_permission(
    *, user: VerifiedUserContext, complex_id: int | None,
    access_token: str, permission_code: str,
    document_scope: bool = False,
) -> DocumentAccessScope:
    """Exact ADMIN grant contract. No fallback to membership-only authorization."""
    if user.account_type != "PERSONAL" or user.role != "ADMIN":
        raise HTTPException(status_code=403, detail="AI permission denied")
    if permission_code not in ("AI_CHAT", "AI_DOCUMENT_READ", "AI_DOCUMENT_WRITE"):
        raise HTTPException(status_code=403, detail="AI permission denied")
    if complex_id is not None and (type(complex_id) is not int or complex_id <= 0):
        raise HTTPException(status_code=422, detail="Invalid complex")
    if document_scope and permission_code == "AI_CHAT":
        raise HTTPException(status_code=403, detail="AI permission denied")
    if not document_scope and permission_code != "AI_CHAT" and complex_id is not None:
        raise HTTPException(status_code=422, detail="Document permission requires organization scope")
    if not access_token or not access_token.strip():
        raise HTTPException(status_code=401, detail="Authentication required")
    if len(get_settings().ai_authz_key.encode("utf-8")) < 43:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    response = await _request_member_authorization(
        access_token=access_token, organization_id=user.organization_id,
        complex_id=complex_id, permission_code=permission_code,
        **({"document_scope": True} if document_scope else {}),
    )
    if response.status_code in (401, 403):
        raise HTTPException(status_code=response.status_code, detail="AI permission denied")
    if response.status_code != 200:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    try:
        result = response.json()
        data = result["data"]
        if (not isinstance(data, dict) or type(result["success"]) is not bool
                or type(data["allowed"]) is not bool
                or any(type(data[k]) is not int for k in
                       ("memberId", "organizationId", "membershipId"))
                or (data["complexId"] is not None and type(data["complexId"]) is not int)
                or not isinstance(data["permissionCodes"], list)):
            raise ValueError("Invalid response types")
    except (ValueError, KeyError, TypeError, IndexError):
        raise HTTPException(status_code=503, detail="Invalid authorization response")
    kind = data.get("organizationKind")
    expected_scope = (
        kind == "FACTORY" and complex_id is None
        or kind == "BUILDING" and
        (((permission_code == "AI_CHAT" or document_scope) and complex_id is not None)
         or (permission_code != "AI_CHAT" and not document_scope and complex_id is None))
    )
    if not (result["success"] and data["allowed"] and data["membershipId"] > 0
            and data["memberId"] == user.member_id
            and data["organizationId"] == user.organization_id
            and data["complexId"] == complex_id and expected_scope
            and data.get("role") == "ADMIN" and data.get("accountType") == "PERSONAL"
            and data.get("adminKind") in ("OWNER", "DELEGATED")
            and data["permissionCodes"] == [permission_code]):
        raise HTTPException(status_code=403, detail="AI permission denied")
    return DocumentAccessScope(user.member_id, user.organization_id, complex_id)


async def authorize_document_management(*, user: VerifiedUserContext, complex_id: int | None,
                                        access_token: str, permission_code: str) -> DocumentAccessScope:
    """Member validates org grant and exact target scope; no owner-only legacy fallback."""
    return await authorize_admin_permission(user=user, complex_id=complex_id,
        access_token=access_token, permission_code=permission_code, document_scope=True)


async def _authorize_business_read(*, user: VerifiedUserContext, complex_id: int | None,
                                   access_token: str, asset: bool = False, workorder: bool = False) -> None:
    """Reuse the exact downstream read decision; no write operation is selectable."""
    if user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        raise HTTPException(status_code=403, detail="Business data access denied")
    if workorder and user.role != "ADMIN":
        raise HTTPException(status_code=403, detail="WorkOrder administrator access denied")
    if not access_token or not access_token.strip():
        raise HTTPException(status_code=401, detail="Authentication required")
    if complex_id is not None and (type(complex_id) is not int or complex_id <= 0):
        raise HTTPException(status_code=422, detail="Invalid complex")
    if len(get_settings().ai_authz_key.encode("utf-8")) < 43:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    response = await _request_member_authorization(access_token=access_token,
        organization_id=user.organization_id, complex_id=complex_id, **({'workorder_admin_read': True} if workorder else {'asset_read': True} if asset else {'inventory_read': True}))
    if response.status_code in (401, 403):
        raise HTTPException(status_code=response.status_code, detail="Business data access denied")
    if response.status_code != 200:
        raise HTTPException(status_code=503, detail="Authorization unavailable")
    try:
        result = response.json()
        data = result["data"]
        if (type(result["success"]) is not bool or type(data["allowed"]) is not bool
            or any(type(data[k]) is not int for k in ("memberId","organizationId","membershipId"))
            or (data["complexId"] is not None and type(data["complexId"]) is not int)):
            raise ValueError("Invalid decision")
    except (ValueError, KeyError, TypeError, IndexError):
        raise HTTPException(status_code=503, detail="Invalid authorization response")
    if not (result["success"] and data["allowed"] and data["membershipId"] > 0
        and data["memberId"] == user.member_id and data["organizationId"] == user.organization_id
        and data["complexId"] == complex_id and data.get("role") == user.role
        and data.get("accountType") == "PERSONAL" and data.get("operation") == ("WORKORDER_ADMIN_READ" if workorder else "ASSET_READ" if asset else "PART_READ")
        and ((data.get("organizationKind") == "FACTORY" and complex_id is None)
             or (data.get("organizationKind") == "BUILDING" and complex_id is not None))
        and ((user.role == "ADMIN" and data.get("adminKind") in ("OWNER","DELEGATED"))
             or (user.role == "TECHNICIAN" and data.get("adminKind") is None))):
        raise HTTPException(status_code=403, detail="Business data access denied")


async def authorize_inventory_read(*, user: VerifiedUserContext, complex_id: int | None, access_token: str) -> None:
    await _authorize_business_read(user=user, complex_id=complex_id, access_token=access_token)


async def authorize_asset_read(*, user: VerifiedUserContext, complex_id: int | None, access_token: str) -> None:
    await _authorize_business_read(user=user, complex_id=complex_id, access_token=access_token, asset=True)


async def authorize_workorder_admin_read(*, user: VerifiedUserContext, complex_id: int | None, access_token: str) -> None:
    """List capability only; technicians must use the resource-specific check."""
    await _authorize_business_read(user=user, complex_id=complex_id, access_token=access_token, workorder=True)


async def authorize_workorder_my_read(*, user: VerifiedUserContext, complex_id: int | None, access_token: str) -> None:
    """Live technician-list scope, matching WorkOrder /my requireTechnician.

    This is not an administrator grant or an individual assignment decision.
    The existing Member WORKORDER_READ operation provides exact scope and role.
    """
    if user.account_type != "PERSONAL" or user.role != "TECHNICIAN":
        raise HTTPException(403, "WorkOrder technician access denied")
    if not isinstance(access_token, str) or not access_token.strip():
        raise HTTPException(401, "Authentication required")
    if (any(type(v) is not int or not 0 < v <= 2**63-1 for v in (user.member_id, user.organization_id))
            or (complex_id is not None and (type(complex_id) is not int or not 0 < complex_id <= 2**63-1))):
        raise HTTPException(422, "Invalid WorkOrder scope")
    if len(get_settings().ai_authz_key.encode("utf-8")) < 43:
        raise HTTPException(503, "Authorization unavailable")
    response = await _request_member_authorization(
        access_token=access_token, organization_id=user.organization_id, complex_id=complex_id, workorder_my_read=True)
    if response.status_code in (401, 403):
        raise HTTPException(response.status_code, "WorkOrder technician access denied")
    if response.status_code != 200:
        raise HTTPException(503, "Authorization unavailable")
    try:
        result = response.json()
        data = result["data"]
        if (not isinstance(data, dict) or type(result["success"]) is not bool
                or type(data["allowed"]) is not bool
                or any(type(data[k]) is not int for k in ("memberId", "organizationId", "membershipId"))
                or (data["complexId"] is not None and type(data["complexId"]) is not int)):
            raise ValueError("Invalid decision")
    except (ValueError, KeyError, TypeError, IndexError):
        raise HTTPException(503, "Invalid authorization response") from None
    if not (result["success"] and data["allowed"] and data["membershipId"] > 0
            and data["memberId"] == user.member_id and data["organizationId"] == user.organization_id
            and data["complexId"] == complex_id and data.get("role") == "TECHNICIAN"
            and data.get("accountType") == "PERSONAL" and data.get("adminKind") is None
            and data.get("operation") == "WORKORDER_READ"
            and ((data.get("organizationKind") == "FACTORY" and complex_id is None)
                 or (data.get("organizationKind") == "BUILDING" and complex_id is not None))):
        raise HTTPException(403, "WorkOrder technician access denied")
