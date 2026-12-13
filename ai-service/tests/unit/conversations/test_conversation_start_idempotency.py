import asyncio
from contextlib import nullcontext
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import pytest
from fastapi import HTTPException

from app.conversations import service
from app.db.repositories.idempotency_repository import (
    IdempotencyConflict,
    IdempotencyKeyReuse,
)
from app.schemas.auth import VerifiedUserContext
from app.schemas.conversation import ConversationStartRequest


@pytest.fixture(autouse=True)
def mock_start_dependencies(monkeypatch):
    """멱등성 검증에 필요한 외부 권한 및 업무 Tool 의존성을 대체."""

    monkeypatch.setattr(
        service,
        "_recheck_chat_permission",
        AsyncMock(),
    )

    monkeypatch.setattr(
        service,
        "effective_document_role",
        AsyncMock(return_value="ADMIN"),
    )

    monkeypatch.setattr(
        service,
        "effective_inventory_access",
        AsyncMock(return_value=True),
    )

    monkeypatch.setattr(
        service,
        "effective_asset_access",
        AsyncMock(return_value=True),
    )

    # Inventory Tool
    monkeypatch.setattr(
        service,
        "create_inventory_tools",
        Mock(return_value=[]),
    )

    # Asset Tool
    monkeypatch.setattr(
        service,
        "create_asset_tools",
        Mock(return_value=[]),
    )

    # WorkOrder Tool - 추가
    monkeypatch.setattr(
        service,
        "create_workorder_tools",
        Mock(return_value=[]),
    )

    # Booking Tool - 추가
    monkeypatch.setattr(
        service,
        "create_booking_tools",
        Mock(return_value=[]),
    )


def make_params():
    """테스트용 최초 채팅 요청 파라미터."""

    return {
        "body": ConversationStartRequest(
            message="펌프 점검 방법",
            complex_id=None,
            top_k=3,
        ),
        "user": VerifiedUserContext(
            member_id=10,
            organization_id=1,
            role="ADMIN",
        ),
        "access_token": "test-token",
        "request_key": uuid4(),
    }


def mock_claim(monkeypatch, result):
    """DB의 요청 선점 함수를 Mock으로 교체."""

    claim = Mock(return_value=result)

    monkeypatch.setattr(
        service,
        "claim_request",
        claim,
    )

    return claim


@pytest.mark.asyncio
async def test_completed_request_returns_cached_response(
    monkeypatch,
):
    """완료된 동일 요청은 AI를 다시 실행하지 않는다."""

    cached = {
        "conversation": {"id": str(uuid4())},
        "user_message": {"content": "펌프 점검 방법"},
        "assistant_message": {"content": "점검 답변"},
    }

    mock_claim(monkeypatch, (None, cached))

    # Cached responses are re-authorized against the current document ACL.
    monkeypatch.setattr(
        service, "connect_database", lambda: nullcontext(object())
    )
    monkeypatch.setattr(
        service, "mask_cached_response",
        lambda response, connection, **kwargs: response,
    )

    run_chat = AsyncMock()
    monkeypatch.setattr(service, "run_chat", run_chat)

    result = await service.start_conversation_message(
        **make_params()
    )

    assert result == cached
    run_chat.assert_not_awaited()


@pytest.mark.asyncio
async def test_reused_key_with_different_payload_returns_409(
    monkeypatch,
):
    """같은 키를 다른 요청에 사용하면 409를 반환한다."""

    claim = Mock(side_effect=IdempotencyKeyReuse())

    monkeypatch.setattr(
        service,
        "claim_request",
        claim,
    )

    with pytest.raises(HTTPException) as exc:
        await service.start_conversation_message(
            **make_params()
        )

    assert exc.value.status_code == 409
    assert exc.value.detail == "IDEMPOTENCY_KEY_REUSE"


@pytest.mark.asyncio
async def test_processing_request_returns_409(monkeypatch):
    """이미 처리 중인 요청은 중복 실행하지 않는다."""

    claim = Mock(side_effect=IdempotencyConflict())

    monkeypatch.setattr(
        service,
        "claim_request",
        claim,
    )

    with pytest.raises(HTTPException) as exc:
        await service.start_conversation_message(
            **make_params()
        )

    assert exc.value.status_code == 409
    assert exc.value.detail == "Request already processing"


@pytest.mark.asyncio
async def test_llm_failure_releases_request(monkeypatch):
    """AI 실행 실패 시 소유한 요청의 선점을 해제한다."""

    owner_token = uuid4()
    claim = mock_claim(monkeypatch, (owner_token, None))

    monkeypatch.setattr(
        service,
        "create_document_tools",
        Mock(return_value=[]),
    )

    run_chat = AsyncMock(
        side_effect=RuntimeError("LLM unavailable")
    )
    monkeypatch.setattr(service, "run_chat", run_chat)

    release = Mock()
    monkeypatch.setattr(service, "release_request", release)

    params = make_params()

    with pytest.raises(
        RuntimeError,
        match="LLM unavailable",
    ):
        await service.start_conversation_message(**params)

    claim.assert_called_once()
    run_chat.assert_awaited_once()

    release.assert_called_once_with(
        member_id=10,
        organization_id=1,
        operation="START",
        request_key=params["request_key"],
        owner_token=owner_token,
    )


@pytest.mark.asyncio
async def test_acl_failure_after_save_reuses_completed_request(
    monkeypatch,
):
    """저장 후 ACL 검사 실패 시 같은 키로 AI를 재실행하지 않는다."""

    params = make_params()
    owner_token = uuid4()

    cached = {
        "conversation": {"id": str(uuid4())},
        "user_message": {"content": "펌프 점검 방법"},
        "assistant_message": {"content": "점검 답변"},
    }

    claim = Mock(
        side_effect=[
            (owner_token, None),
            (None, cached),
        ]
    )
    monkeypatch.setattr(service, "claim_request", claim)

    monkeypatch.setattr(
        service,
        "create_document_tools",
        Mock(return_value=[]),
    )

    run_chat = AsyncMock(return_value="점검 답변")
    monkeypatch.setattr(service, "run_chat", run_chat)

    save = Mock(return_value=cached)
    monkeypatch.setattr(
        service.repo,
        "save_started_conversation",
        save,
    )

    monkeypatch.setattr(
        service,
        "connect_database",
        lambda: nullcontext(object()),
    )

    # 최초 응답 검사에서 DB 오류가 발생하는 상황
    monkeypatch.setattr(
        service,
        "_sanitize_response",
        Mock(side_effect=RuntimeError("ACL database unavailable")),
    )

    release = Mock()
    monkeypatch.setattr(service, "release_request", release)

    with pytest.raises(
        RuntimeError,
        match="ACL database unavailable",
    ):
        await service.start_conversation_message(**params)

    # 두 번째 요청에서는 저장된 응답을 ACL 검사 후 반환
    monkeypatch.setattr(
        service,
        "mask_cached_response",
        lambda response, connection, **kwargs: response,
    )

    result = await service.start_conversation_message(**params)

    assert result == cached
    assert claim.call_count == 2
    run_chat.assert_awaited_once()
    save.assert_called_once()


@pytest.mark.asyncio
async def test_cancelled_start_releases_owned_request_and_stops_renewal(monkeypatch):
    owner_token = uuid4()
    params = make_params()
    mock_claim(monkeypatch, (owner_token, None))
    monkeypatch.setattr(service, "create_document_tools", Mock(return_value=[]))
    monkeypatch.setattr(service, "create_inventory_tools", Mock(return_value=[]))
    entered = asyncio.Event()
    renewal_started = asyncio.Event()
    renewal_stopped = asyncio.Event()

    async def run_chat(*args, **kwargs):
        entered.set()
        await asyncio.Future()

    async def renew(**identity):
        renewal_started.set()
        try:
            await asyncio.Future()
        finally:
            renewal_stopped.set()

    monkeypatch.setattr(service, "run_chat", run_chat)
    monkeypatch.setattr(service, "_maintain_request_lease", renew)
    release = Mock()
    monkeypatch.setattr(service, "release_request", release)
    save = Mock()
    monkeypatch.setattr(service.repo, "save_started_conversation", save)

    task = asyncio.create_task(service.start_conversation_message(**params))
    try:
        await asyncio.wait_for(entered.wait(), timeout=2)
        await asyncio.wait_for(renewal_started.wait(), timeout=2)
    finally:
        task.cancel()
        with pytest.raises(asyncio.CancelledError):
            await task

    release.assert_called_once_with(
        member_id=10,
        organization_id=1,
        operation="START",
        request_key=params["request_key"],
        owner_token=owner_token,
    )
    assert renewal_stopped.is_set()
    save.assert_not_called()
