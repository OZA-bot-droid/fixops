from contextlib import nullcontext
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import pytest
from fastapi import HTTPException

from app.conversations import service
from app.db.repositories.conversation_repository import (
    ConversationConflictError,
)
from app.db.repositories.idempotency_repository import (
    IdempotencyConflict,
    IdempotencyKeyReuse,
)
from app.schemas.auth import VerifiedUserContext
from app.schemas.conversation import MessageCreate


def make_params():
    return {
        "conversation_id": uuid4(),
        "body": MessageCreate(
            message="펌프 점검 방법",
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


def setup_context(monkeypatch):
    """기존 채팅방 조회 및 이력 처리를 Mock으로 대체."""

    monkeypatch.setattr(
        service,
        "_load_conversation_context",
        Mock(return_value=(
            {
                "complex_id": None,
                "next_message_seq": 3,
            },
            [],
        )),
    )

    monkeypatch.setattr(
        service,
        "build_conversation_history",
        Mock(return_value=[]),
    )

    monkeypatch.setattr(
        service,
        "get_settings",
        Mock(return_value=SimpleNamespace(
            agent_history_token_budget=2000,
            openai_model="test-model",
        )),
    )

    monkeypatch.setattr(
        service,
        "trim_history_by_tokens",
        Mock(return_value=[]),
    )

    monkeypatch.setattr(
        service,
        "count_history_tokens",
        Mock(return_value=0),
    )

    monkeypatch.setattr(
        service,
        "create_document_tools",
        Mock(return_value=[]),
    )

    # 실제 외부 권한 검증 요청 차단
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


@pytest.mark.asyncio
async def test_completed_request_returns_cached_response(
    monkeypatch,
):
    """완료된 메시지 요청은 Agent를 재실행하지 않는다."""

    setup_context(monkeypatch)

    cached = {
        "user_message": {"content": "펌프 점검 방법"},
        "assistant_message": {"content": "점검 답변"},
    }

    monkeypatch.setattr(
        service,
        "claim_request",
        Mock(return_value=(None, cached)),
    )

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

    result = await service.send_conversation_message(
        **make_params()
    )

    assert result == cached
    run_chat.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "error,expected_detail",
    [
        (
            IdempotencyKeyReuse(),
            "IDEMPOTENCY_KEY_REUSE",
        ),
        (
            IdempotencyConflict(),
            "Request already processing",
        ),
    ],
)
async def test_duplicate_request_returns_409(
    monkeypatch,
    error,
    expected_detail,
):
    """키 재사용 또는 처리 중인 요청은 409를 반환한다."""

    setup_context(monkeypatch)

    monkeypatch.setattr(
        service,
        "claim_request",
        Mock(side_effect=error),
    )

    with pytest.raises(HTTPException) as exc:
        await service.send_conversation_message(
            **make_params()
        )

    assert exc.value.status_code == 409
    assert exc.value.detail == expected_detail


@pytest.mark.asyncio
async def test_llm_failure_releases_request(monkeypatch):
    """LLM 실패 시 요청 선점을 해제한다."""

    setup_context(monkeypatch)

    owner_token = uuid4()

    monkeypatch.setattr(
        service,
        "claim_request",
        Mock(return_value=(owner_token, None)),
    )

    monkeypatch.setattr(
        service,
        "run_chat",
        AsyncMock(
            side_effect=RuntimeError("LLM unavailable")
        ),
    )

    release = Mock()
    monkeypatch.setattr(
        service,
        "release_request",
        release,
    )

    params = make_params()

    with pytest.raises(
        RuntimeError,
        match="LLM unavailable",
    ):
        await service.send_conversation_message(**params)

    release.assert_called_once_with(
        member_id=10,
        organization_id=1,
        operation="MESSAGE",
        request_key=params["request_key"],
        owner_token=owner_token,
    )


@pytest.mark.asyncio
async def test_save_conflict_returns_409(monkeypatch):
    """AI 실행 중 대화가 변경되면 충돌을 반환한다."""

    setup_context(monkeypatch)

    owner_token = uuid4()

    monkeypatch.setattr(
        service,
        "claim_request",
        Mock(return_value=(owner_token, None)),
    )

    monkeypatch.setattr(
        service,
        "run_chat",
        AsyncMock(return_value="정상 답변"),
    )

    monkeypatch.setattr(
        service,
        "_save_conversation_messages",
        Mock(
            side_effect=ConversationConflictError(
                "Conversation changed"
            )
        ),
    )

    release = Mock()
    monkeypatch.setattr(
        service,
        "release_request",
        release,
    )

    with pytest.raises(HTTPException) as exc:
        await service.send_conversation_message(
            **make_params()
        )

    assert exc.value.status_code == 409
    assert exc.value.detail == (
        "Conversation changed during execution"
    )

    release.assert_called_once()


@pytest.mark.asyncio
async def test_acl_failure_after_message_save_reuses_completed_request(
    monkeypatch,
):
    """저장 후 ACL 실패 시 동일 MESSAGE 요청을 중복 실행하지 않는다."""
    setup_context(monkeypatch)

    params = make_params()
    owner_token = uuid4()

    cached = {
        "user_message": {
            "role": "user",
            "content": "펌프 점검 방법",
        },
        "assistant_message": {
            "role": "assistant",
            "content": "정상 답변",
            "sources": [],
        },
    }

    claim = Mock(
        side_effect=[
            (owner_token, None),
            (None, cached),
        ]
    )
    monkeypatch.setattr(service, "claim_request", claim)

    run_chat = AsyncMock(return_value="정상 답변")
    monkeypatch.setattr(service, "run_chat", run_chat)

    save = Mock(return_value=(
        cached["user_message"],
        cached["assistant_message"],
    ))
    monkeypatch.setattr(
        service,
        "_save_conversation_messages",
        save,
    )

    # 최초 응답은 이미 저장된 후 ACL 검사에서 실패한다.
    monkeypatch.setattr(
        service,
        "_sanitize_response",
        Mock(side_effect=RuntimeError("ACL check failed")),
    )

    release = Mock()
    monkeypatch.setattr(service, "release_request", release)

    with pytest.raises(RuntimeError, match="ACL check failed"):
        await service.send_conversation_message(**params)

    # 동일 요청 키 재전송 시에는 완료된 캐시를 반환한다.
    monkeypatch.setattr(
        service,
        "connect_database",
        lambda: nullcontext(object()),
    )
    monkeypatch.setattr(
        service,
        "mask_cached_response",
        lambda response, connection, **kwargs: response,
    )

    result = await service.send_conversation_message(**params)

    assert result == cached
    assert claim.call_count == 2

    # 저장 실패 후 재실행된 것이 아니라 기존 결과를 재사용한다.
    run_chat.assert_awaited_once()
    save.assert_called_once()
    release.assert_called_once()
