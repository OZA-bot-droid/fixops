"""Booking authorization diagnostics preserve the fail-closed contract."""
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from app.integrations import booking_authorization as auth
from app.schemas.auth import VerifiedUserContext


@pytest.mark.asyncio
@pytest.mark.parametrize("status,override,expected,stage", [
    (403, {}, 403, "stage=workorder_http status=403"),
    (404, {}, 403, "stage=workorder_http status=404"),
    (503, {}, 503, "stage=workorder_http status=503"),
    (200, {"role": "ADMIN"}, 403, "stage=decision_mismatch fields=role"),
    (200, {"allowed": False}, 403, "stage=decision_mismatch fields=allowed"),
    (200, {"complexId": 3}, 403, "stage=decision_mismatch fields=complexId"),
    (200, {"operation": "BOOKING_READ"}, 403, "stage=decision_mismatch fields=operation"),
    (200, {"workOrderIds": [19]}, 403, "stage=decision_mismatch fields=workOrderIds"),
    (200, {"memberId": "invalid"}, 503, "stage=invalid_response"),
    (200, {}, None, None),
])
async def test_booking_authorization_diagnostics(monkeypatch, caplog, status, override, expected, stage):
    data = {
        "allowed": True, "memberId": 7, "organizationId": 1,
        "complexId": None, "role": "TECHNICIAN", "accountType": "PERSONAL",
        "operation": "BOOKING_WRITE", "workOrderIds": [18],
    } | override
    post = AsyncMock(return_value=httpx.Response(status, json={
        "success": True, "data": data, "private": "private-response-fixture",
    }))
    client = AsyncMock()
    client.__aenter__.return_value = SimpleNamespace(post=post)
    monkeypatch.setattr(auth.httpx, "AsyncClient", lambda **kwargs: client)
    monkeypatch.setattr(auth, "get_settings", lambda: SimpleNamespace(
        ai_workorder_read_key="k" * 43, workorder_service_url="http://workorder:8083",
        workorder_auth_timeout_seconds=2,
    ))
    args = dict(user=VerifiedUserContext(member_id=7, organization_id=1, role="TECHNICIAN"),
                complex_id=None, access_token="private-token-fixture", work_order_ids=[18])
    if expected is None:
        await auth.authorize_booking_availability(**args)
        assert "[booking authorization] rejected" not in caplog.text
    else:
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_booking_availability(**args)
        assert exc.value.status_code == expected
        assert stage in caplog.text
    post.assert_awaited_once()
    assert post.await_args.kwargs["json"] == {
        "organizationId": 1, "complexId": None, "workOrderIds": [18],
    }
    for secret in ("private-token-fixture", "private-response-fixture", "k" * 43):
        assert secret not in caplog.text
