from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from app.api.routes import conversations as routes
from app.conversations import service
from app.conversations.streaming import stream_agent_response
from app.schemas.auth import VerifiedUserContext

ADMIN=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")

@pytest.mark.asyncio
@pytest.mark.parametrize("complex_id",[None,3])
async def test_admin_uses_exact_chat_permission(monkeypatch,complex_id):
    check=AsyncMock()
    legacy=AsyncMock()
    monkeypatch.setattr(routes,"authorize_admin_permission",check)
    monkeypatch.setattr(routes,"authorize_document_access",legacy)
    await routes.require_chat_scope(user=ADMIN,complex_id=complex_id,access_token="fixture")
    check.assert_awaited_once_with(user=ADMIN,complex_id=complex_id,access_token="fixture",permission_code="AI_CHAT")
    legacy.assert_not_awaited()

@pytest.mark.asyncio
async def test_admin_denial_never_falls_back(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    legacy=AsyncMock()
    monkeypatch.setattr(routes,"authorize_admin_permission",check)
    monkeypatch.setattr(routes,"authorize_document_access",legacy)
    with pytest.raises(HTTPException) as exc:
        await routes.require_chat_scope(user=ADMIN,complex_id=3,access_token="fixture")
    assert exc.value.status_code==403
    legacy.assert_not_awaited()

@pytest.mark.asyncio
async def test_service_recheck_propagates_revocation(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    monkeypatch.setattr(service,"authorize_admin_permission",check)
    with pytest.raises(HTTPException):
        await service._recheck_chat_permission(ADMIN,3,"fixture")
    check.assert_awaited_once_with(user=ADMIN,complex_id=3,access_token="fixture",permission_code="AI_CHAT")

@pytest.mark.asyncio
async def test_revoked_stream_does_not_deliver_saved_answer():
    async def execute(on_event):
        return {"assistant_message":{"content":"private answer"}}
    async def denied():
        raise HTTPException(status_code=403)
    events=[item async for item in stream_agent_response(execute,before_delivery=denied)]
    assert any("ACCESS_DENIED" in item for item in events)
    assert not any("private answer" in item or "event: done" in item or "event: delta" in item for item in events)
