from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from app.api.dependencies import authorization as auth
from app.conversations import access
from app.schemas.auth import VerifiedUserContext

USER=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")
ASSET={"kind":"asset_read"}
PART={"kind":"inventory_read"}

@pytest.mark.parametrize("asset,part",[(True,True),(True,False),(False,True),(False,False)])
def test_independent_capabilities(asset,part):
    message={"role":"assistant","content":"private","sources":[ASSET,PART]}
    ids=access.referenced_document_ids([message])
    allowed=access.get_allowed_document_ids(None,document_ids=ids,member_id=1,
        organization_id=2,complex_id=3,role="USER",asset_allowed=asset,inventory_allowed=part)
    assert access.message_is_accessible(message,allowed)==(asset and part)
    assert access.mask_inaccessible_messages([message],allowed)[0]["sources"]==[]

@pytest.mark.asyncio
async def test_asset_recheck_separate_from_document(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    document=AsyncMock()
    monkeypatch.setattr(access,"authorize_asset_read",check)
    # require_asset_sources currently imports the original function locally.
    monkeypatch.setattr(auth,"authorize_asset_read",check)
    monkeypatch.setattr(access,"authorize_document_management",document)
    await access.require_document_sources(USER,3,"fixture",[ASSET])
    document.assert_not_awaited()
    assert not await access.effective_asset_access(USER,3,"fixture")
    with pytest.raises(HTTPException):
        await access.require_asset_sources(USER,3,"fixture",[ASSET])
    check.reset_mock()
    assert not await access.effective_cached_asset_access(USER,3,"fixture",{"assistant_message":{"sources":[PART]}})
    check.assert_not_awaited()

@pytest.mark.asyncio
@pytest.mark.parametrize("operation,status,expected",[("ASSET_READ",200,200),("PART_READ",200,403),("ASSET_READ",307,503)])
async def test_exact_asset_operation(monkeypatch,operation,status,expected):
    monkeypatch.setattr(auth,"get_settings",lambda:SimpleNamespace(ai_authz_key="a"*43))
    call=AsyncMock(return_value=httpx.Response(status,json={"success":True,"data":{
        "allowed":True,"memberId":1,"membershipId":4,"organizationId":2,"complexId":3,
        "role":"ADMIN","accountType":"PERSONAL","adminKind":"DELEGATED","organizationKind":"BUILDING","operation":operation}}))
    monkeypatch.setattr(auth,"_request_member_authorization",call)
    if expected==200:
        await auth.authorize_asset_read(user=USER,complex_id=3,access_token="fixture")
    else:
        with pytest.raises(HTTPException) as exc:
            await auth.authorize_asset_read(user=USER,complex_id=3,access_token="fixture")
        assert exc.value.status_code==expected
    call.assert_awaited_once_with(access_token="fixture",organization_id=2,complex_id=3,asset_read=True)
