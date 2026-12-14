"""Live booking availability decisions. No grant cache, redirect or fallback."""
import logging
import re

import httpx
from fastapi import HTTPException

from app.core.config import get_settings
from app.schemas.auth import VerifiedUserContext

logger = logging.getLogger(__name__)

MAX_BATCH = 100
MAX_ID = 2**63 - 1

def _positive(value):
    return type(value) is int and 0 < value <= MAX_ID


async def authorize_booking_availability(*, user: VerifiedUserContext, complex_id: int | None,
                                    access_token: str, work_order_ids: list[int]) -> None:
    """Authorize every ID in one batch; return no business data."""
    if user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        logger.warning("[booking authorization] rejected: stage=local_role")
        raise HTTPException(403, "Booking availability access denied")
    if not isinstance(access_token, str) or not re.fullmatch(r"[A-Za-z0-9._~+/=-]+", access_token):
        raise HTTPException(401, "Authentication required")
    if (not _positive(user.member_id) or not _positive(user.organization_id)
        or (complex_id is not None and not _positive(complex_id))
        or not isinstance(work_order_ids, list) or not 1 <= len(work_order_ids) <= MAX_BATCH
        or not all(_positive(i) for i in work_order_ids)
        or len(set(work_order_ids)) != len(work_order_ids)):
        raise HTTPException(422, "Invalid booking availability scope")
    ids = list(work_order_ids)
    settings = get_settings()
    key = settings.ai_workorder_read_key
    if not isinstance(key, str) or not re.fullmatch(r"[A-Za-z0-9_+/=-]{43,}", key) or key.startswith("REPLACE_"):
        raise HTTPException(503, "Booking availability authorization unavailable")
    try:
        url = httpx.URL(settings.workorder_service_url)
        if (url.scheme not in ("http", "https") or not url.host or url.userinfo
                or url.query or url.fragment or url.path not in ("", "/")):
            raise ValueError("Invalid service origin")
        async with httpx.AsyncClient(timeout=settings.workorder_auth_timeout_seconds,
                                     follow_redirects=False, trust_env=False) as client:
            response = await client.post(str(url).rstrip("/") + "/internal/work-orders/booking-availability-check",
                headers={"Authorization": "Bearer " + access_token, "X-FixOps-Service": "ai",
                         "X-FixOps-Service-Key": key},
                json={"organizationId": user.organization_id, "complexId": complex_id,
                      "workOrderIds": ids})
    except (httpx.HTTPError, httpx.InvalidURL, ValueError):
        logger.warning("[booking authorization] rejected: stage=transport_or_origin")
        raise HTTPException(503, "Booking availability authorization unavailable") from None
    # Log only the upstream status, never tokens, IDs, response bodies or headers.
    if response.status_code != 200:
        logger.warning("[booking authorization] rejected: stage=workorder_http status=%d", response.status_code)
    if response.status_code in (401, 403):
        raise HTTPException(response.status_code, "Booking availability access denied")
    if response.status_code == 404:
        raise HTTPException(403, "Booking availability access denied")
    if response.status_code != 200:
        raise HTTPException(503, "Booking availability authorization unavailable")
    try:
        result = response.json()
        data = result["data"]
        if (type(result["success"]) is not bool or type(data["allowed"]) is not bool
                or not _positive(data["memberId"]) or not _positive(data["organizationId"])
                or (data["complexId"] is not None and not _positive(data["complexId"]))
                or not isinstance(data["workOrderIds"], list)
                or not all(_positive(i) for i in data["workOrderIds"])):
            raise ValueError("Invalid decision")
    except (ValueError, KeyError, TypeError, IndexError):
        logger.warning("[booking authorization] rejected: stage=invalid_response")
        raise HTTPException(503, "Invalid Booking availability authorization response") from None
    # Preserve all existing exact-match checks. Only fixed field labels are logged.
    checks = {
        "success": result["success"],
        "allowed": data["allowed"],
        "memberId": data["memberId"] == user.member_id,
        "organizationId": data["organizationId"] == user.organization_id,
        "complexId": data["complexId"] == complex_id,
        "role": data.get("role") == user.role,
        "accountType": data.get("accountType") == "PERSONAL",
        "operation": data.get("operation") == "BOOKING_WRITE",
        "workOrderIds": data["workOrderIds"] == ids,
    }
    mismatches = [field for field, matches in checks.items() if not matches]
    if mismatches:
        logger.warning("[booking authorization] rejected: stage=decision_mismatch fields=%s", ",".join(mismatches))
        raise HTTPException(403, "Booking availability access denied")
