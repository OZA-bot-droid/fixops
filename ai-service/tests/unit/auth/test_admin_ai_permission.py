import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from app.api.dependencies import authorization as auth
from app.schemas.auth import VerifiedUserContext

USER = VerifiedUserContext(member_id=1, organization_id=2, role="ADMIN")
def decision(**changes):
    return {"memberId": 1, "organizationId": 2, "membershipId": 4, "complexId": 3,
                "role": "ADMIN", "accountType": "PERSONAL", "adminKind": "DELEGATED",
                "organizationKind": "BUILDING", "allowed": True, "permissionCodes": ["AI_CHAT"]} | changes

@pytest.fixture(autouse=True)
def settings(monkeypatch):
    monkeypatch.setattr(auth, "get_settings", lambda: SimpleNamespace(
        ai_authz_key="x"*43, member_service_url="http://member",
        member_auth_max_retries=0, member_auth_timeout_seconds=5))

@pytest.mark.asyncio
@pytest.mark.parametrize("changes,status", [
    ({},200), ({"adminKind":"OWNER"},200), ({"adminKind":"UNKNOWN"},403),
    ({"memberId":9},403), ({"organizationId":9},403), ({"complexId":9},403),
    ({"complexId":True},503), ({"membershipId":0},403), ({"allowed":False},403),
    ({"permissionCodes":["AI_DOCUMENT_READ"]},403),
    ({"permissionCodes":["AI_CHAT","AI_DOCUMENT_READ"]},403),
    ({"accountType":"HOUSEHOLD"},403), ({"role":"TECHNICIAN"},403),
])
async def test_exact_decision(monkeypatch, changes, status):
    call=AsyncMock(return_value=httpx.Response(200,json={"success":True,"data":decision(**changes)}))
    monkeypatch.setattr(auth,"_request_member_authorization",call)
    args={"user": USER,"complex_id": 3,"access_token": "fixture","permission_code": "AI_CHAT"}
    if status==200:
        assert (await auth.authorize_admin_permission(**args)).complex_id==3
    else:
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_admin_permission(**args)
        assert exc.value.status_code==status
    call.assert_awaited_once_with(access_token="fixture",organization_id=2,complex_id=3,permission_code="AI_CHAT")

@pytest.mark.asyncio
@pytest.mark.parametrize("status,expected",[(401,401),(403,403),(307,503),(500,503)])
async def test_no_fallback(monkeypatch,status,expected):
    call=AsyncMock(return_value=httpx.Response(status,json={"success":True,"data":decision()}))
    monkeypatch.setattr(auth,"_request_member_authorization",call)
    with pytest.raises(HTTPException) as exc:
        await auth.authorize_admin_permission(user=USER,complex_id=3,access_token="fixture",permission_code="AI_CHAT")
    assert exc.value.status_code==expected
    assert call.await_count==1

@pytest.mark.asyncio
async def test_exact_http_contract_and_document_scope(monkeypatch):
    requests=[]
    def handler(request):
        requests.append(request)
        return httpx.Response(200,json={"success":True,"data":decision(complexId=None,permissionCodes=["AI_DOCUMENT_READ"])})
    async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
        monkeypatch.setattr(auth,"_member_client",client)
        await auth.authorize_admin_permission(user=USER,complex_id=None,access_token="fixture",permission_code="AI_DOCUMENT_READ")
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_admin_permission(user=USER,complex_id=3,access_token="fixture",permission_code="AI_DOCUMENT_READ")
        assert exc.value.status_code==422
    assert len(requests)==1
    r=requests[0]
    assert r.url.path=="/internal/authorization/permissions/check"
    assert r.headers["Authorization"]=="Bearer fixture"
    assert r.headers["X-FixOps-Service"]=="ai"
    assert r.headers["X-FixOps-Service-Key"]=="x"*43
    assert json.loads(r.content)=={"organizationId":2,"complexId":None,"permissionCodes":["AI_DOCUMENT_READ"]}
