import os
from contextlib import contextmanager
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import psycopg
import pytest

from app.conversations import service
from app.db.repositories import idempotency_repository
from app.schemas.auth import VerifiedUserContext
from app.schemas.conversation import ConversationStartRequest


@pytest.mark.asyncio
async def test_completed_start_is_not_duplicated_after_acl_failure(
    monkeypatch,
):
    """저장 성공 후 응답 검사 실패 시 동일 요청은 재저장되지 않는다."""

    url = os.getenv("RAG_TEST_DATABASE_URL")
    if not url:
        pytest.fail("RAG_TEST_DATABASE_URL is required")

    @contextmanager
    def test_connect():
        with psycopg.connect(url) as connection:
            yield connection

    # 실제 서비스처럼 요청 선점과 메시지 저장에 별도 연결 사용
    monkeypatch.setattr(service, "connect_database", test_connect)
    monkeypatch.setattr(
        idempotency_repository,
        "connect_database",
        test_connect,
    )

    user = VerifiedUserContext(
        member_id=uuid4().int % (2**62 - 1) + 1,
        organization_id=uuid4().int % (2**62 - 1) + 1,
        role="USER",
    )
    request_key = uuid4()

    params = {
        "body": ConversationStartRequest(
            message="일반 채팅 테스트",
            complex_id=None,
        ),
        "user": user,
        "access_token": "test-token",
        "request_key": request_key,
    }

    monkeypatch.setattr(
        service,
        "create_document_tools",
        Mock(return_value=[]),
    )

    run_chat = AsyncMock(return_value="정상 AI 답변")
    monkeypatch.setattr(service, "run_chat", run_chat)

    # 저장 이후 반환 직전의 ACL 검사만 실패시킨다.
    monkeypatch.setattr(
        service,
        "_sanitize_response",
        Mock(side_effect=RuntimeError("ACL check failed")),
    )

    key_params = (
        user.member_id,
        user.organization_id,
        "START",
        request_key,
    )

    try:
        with pytest.raises(RuntimeError, match="ACL check failed"):
            await service.start_conversation_message(**params)

        # 실패한 HTTP 응답과 무관하게 DB 저장은 완료되어야 한다.
        with test_connect() as connection:
            first = connection.execute(
                """
                SELECT status, conversation_id
                FROM ai_message_requests
                WHERE member_id = %s
                  AND organization_id = %s
                  AND operation = %s
                  AND request_key = %s
                """,
                key_params,
            ).fetchone()

        assert first is not None
        assert first[0] == "COMPLETED"
        conversation_id = first[1]
        assert conversation_id is not None

        # 같은 키로 재요청한다.
        # 캐시 경로는 _sanitize_response가 아니라
        # mask_cached_response를 사용한다.
        response = await service.start_conversation_message(**params)

        assert str(response["conversation"]["id"]) == str(
            conversation_id
        )

        with test_connect() as connection:
            conversation_count = connection.execute(
                """
                SELECT count(*)
                FROM ai_conversations
                WHERE id = %s
                """,
                (conversation_id,),
            ).fetchone()[0]

            message_counts = dict(connection.execute(
                """
                SELECT role, count(*)
                FROM ai_messages
                WHERE conversation_id = %s
                GROUP BY role
                """,
                (conversation_id,),
            ).fetchall())

        assert conversation_count == 1
        assert message_counts == {"user": 1, "assistant": 1}
        run_chat.assert_awaited_once()

    finally:
        # 전용 테스트 DB에서 생성한 데이터만 정리한다.
        with test_connect() as connection:
            row = connection.execute(
                """
                SELECT conversation_id
                FROM ai_message_requests
                WHERE member_id = %s
                  AND organization_id = %s
                  AND operation = %s
                  AND request_key = %s
                """,
                key_params,
            ).fetchone()

            connection.execute(
                """
                DELETE FROM ai_message_requests
                WHERE member_id = %s
                  AND organization_id = %s
                  AND operation = %s
                  AND request_key = %s
                """,
                key_params,
            )

            if row is not None and row[0] is not None:
                connection.execute(
                    "DELETE FROM ai_messages WHERE conversation_id = %s",
                    (row[0],),
                )
                connection.execute(
                    "DELETE FROM ai_conversations WHERE id = %s",
                    (row[0],),
                )
