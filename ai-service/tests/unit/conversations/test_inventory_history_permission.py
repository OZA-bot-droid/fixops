from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from app.conversations import access
from app.conversations.access import (
    INVENTORY_READ,
    filter_history_messages,
    mask_inaccessible_messages,
    message_is_accessible,
    referenced_document_ids,
    require_document_sources,
    require_inventory_sources,
)
from app.schemas.auth import VerifiedUserContext

MARKER={"kind":"inventory_read"}
USER=VerifiedUserContext(member_id=1,organization_id=2,role="ADMIN")

def test_inventory_history_is_conservatively_hidden():
    message={"role":"assistant","content":"private stock","sources":[MARKER]}
    assert referenced_document_ids([message])=={INVENTORY_READ}
    assert not message_is_accessible(message,set())
    assert filter_history_messages([{"role":"user","content":"stock"},message],set())==[]
    assert "private stock" not in mask_inaccessible_messages([message],set())[0]["content"]
    assert mask_inaccessible_messages([message],{INVENTORY_READ})[0]["sources"]==[]

@pytest.mark.asyncio
async def test_inventory_marker_requires_only_inventory_permission(monkeypatch):
    check=AsyncMock(side_effect=HTTPException(status_code=403))
    document=AsyncMock()
    monkeypatch.setattr(access,"authorize_inventory_read",check)
    monkeypatch.setattr(access,"authorize_document_management",document)
    await require_document_sources(USER,3,"fixture",[MARKER])
    document.assert_not_awaited()
    with pytest.raises(HTTPException) as exc:
        await require_inventory_sources(USER,3,"fixture",[MARKER])
    assert exc.value.status_code==403
    check.assert_awaited_once_with(user=USER,complex_id=3,access_token="fixture")


@pytest.mark.asyncio
async def test_live_inventory_capability_independent_of_document_role(monkeypatch):
    from app.conversations.access import (
        effective_inventory_access,
        get_allowed_document_ids,
    )
    check=AsyncMock(return_value=None)
    monkeypatch.setattr(access,"authorize_inventory_read",check)
    assert await effective_inventory_access(USER,3,"fixture") is True
    message={"role":"assistant","content":"stock","sources":[MARKER]}
    allowed=get_allowed_document_ids(None, document_ids={INVENTORY_READ},
        member_id=1,organization_id=2,complex_id=3,role="USER",inventory_allowed=True)
    assert message_is_accessible(message,allowed)
    check.side_effect=HTTPException(status_code=403)
    assert await effective_inventory_access(USER,3,"fixture") is False
    check.side_effect=HTTPException(status_code=503)
    with pytest.raises(HTTPException) as exc:
        await effective_inventory_access(USER,3,"fixture")
    assert exc.value.status_code==503
