from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from app.api.dependencies import authorization as auth
from app.schemas.auth import VerifiedUserContext


@pytest.mark.asyncio
@pytest.mark.parametrize("changes,status", [({},200), ({"occupancyVersion":1},403),
    ({"complexId":99},403), ({"role":"ADMIN"},403), ({"occupancyVersion":True},503)])
async def test_live_household_response(monkeypatch, changes, status):
    user = VerifiedUserContext(member_id=1, organization_id=2, role="USER",
                               account_type="HOUSEHOLD", occupancy_version=2)
    data = {"memberId": 1, "organizationId": 2, "complexId": 3, "membershipId": 4,
                "role": "USER", "accountType": "HOUSEHOLD", "organizationKind": "BUILDING",
                "occupancyVersion": 2, "allowed": True}
    data.update(changes)
    monkeypatch.setattr(auth, "get_settings", lambda: SimpleNamespace(ai_authz_key="x"*43))
    monkeypatch.setattr(auth, "_request_member_authorization",
                        AsyncMock(return_value=httpx.Response(200,json={"success":True,"data":data})))
    if status == 200:
        await auth.authorize_household_chat(user=user, complex_id=3, access_token="token")
    else:
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_household_chat(user=user, complex_id=3, access_token="token")
        assert exc.value.status_code == status
