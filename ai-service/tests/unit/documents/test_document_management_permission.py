import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from app.api.dependencies import authorization as auth
from app.api.routes import documents
from app.schemas.auth import VerifiedUserContext

USER=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")

@pytest.mark.asyncio
@pytest.mark.parametrize("permission",["AI_DOCUMENT_READ","AI_DOCUMENT_WRITE"])
async def test_document_scope_contract(monkeypatch,permission):
    requests=[]
    def handler(request):
        requests.append(request)
        return httpx.Response(200,json={"success":True,"data":{
            "allowed":True,"memberId":1,"membershipId":4,"organizationId":2,
            "complexId":3,"organizationKind":"BUILDING","role":"ADMIN",
            "accountType":"PERSONAL","adminKind":"DELEGATED","permissionCodes":[permission]}})
    monkeypatch.setattr(auth,"get_settings",lambda:SimpleNamespace(
        ai_authz_key="x"*43,member_service_url="http://member",
        member_auth_max_retries=0,member_auth_timeout_seconds=5))
    async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
        monkeypatch.setattr(auth,"_member_client",client)
        scope=await auth.authorize_document_management(user=USER,complex_id=3,
            access_token="fixture",permission_code=permission)
    assert scope.complex_id==3
    assert len(requests)==1
    assert requests[0].url.path=="/internal/authorization/ai-document/check"
    assert json.loads(requests[0].content)=={"organizationId":2,"complexId":3,"permissionCode":permission}

@pytest.mark.asyncio
@pytest.mark.parametrize("name,permission",[
    ("upload_document","AI_DOCUMENT_WRITE"),("list_documents","AI_DOCUMENT_READ"),
    ("delete_document","AI_DOCUMENT_WRITE"),("revoke_document_grant","AI_DOCUMENT_WRITE"),
    ("update_document_visibility","AI_DOCUMENT_WRITE")])
async def test_denied_route_never_executes_document_work(monkeypatch,name,permission):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    work=AsyncMock()
    monkeypatch.setattr(documents,"authorize_document_management",check)
    monkeypatch.setattr(documents,"run_in_threadpool",work)
    args={"user": USER,"complex_id": 3,"access_token": "fixture"}
    if name=="upload_document":
        args.update(file=SimpleNamespace(filename="test.pdf",read=AsyncMock()),visibility="RESTRICTED")
    elif name!="list_documents":
        args["document_id"]=5
    if name=="revoke_document_grant":args["member_id"]=9
    if name=="update_document_visibility":args["body"]=documents.DocumentVisibilityRequest(visibility="COMPLEX")
    with pytest.raises(HTTPException) as exc:
        await getattr(documents,name)(**args)
    assert exc.value.status_code==403
    check.assert_awaited_once_with(user=USER,complex_id=3,access_token="fixture",permission_code=permission)
    work.assert_not_awaited()
    if name=="upload_document":args["file"].read.assert_not_awaited()


@pytest.mark.asyncio
async def test_upload_rechecks_permission_before_persist(
    monkeypatch,
):
    """PDF 업로드 도중 권한이 회수되면 저장을 차단한다."""
    scope = SimpleNamespace(
        member_id=1,
        organization_id=2,
        complex_id=3,
    )

    check = AsyncMock(
        side_effect=[
            scope,
            HTTPException(status_code=403),
        ],
    )

    monkeypatch.setattr(
        documents,
        "authorize_document_management",
        check,
    )

    def fake_save_pdf_document(**kwargs):
        kwargs["before_persist"]()

        pytest.fail(
            "Persistence must not run after authorization failure"
        )

    monkeypatch.setattr(
        documents,
        "save_pdf_document",
        fake_save_pdf_document,
    )

    file = SimpleNamespace(
        filename="manual.pdf",
        read=AsyncMock(return_value=b"%PDF-test"),
    )

    with pytest.raises(HTTPException) as exc:
        await documents.upload_document(
            file=file,
            complex_id=3,
            user=USER,
            access_token="fixture",
            visibility="RESTRICTED",
        )

    assert exc.value.status_code == 403
    assert check.await_count == 2
