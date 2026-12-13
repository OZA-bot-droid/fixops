import hashlib
import json
from uuid import UUID, uuid4

import psycopg
from fastapi.encoders import jsonable_encoder
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb

from app.db.repositories.idempotency_repository import (
    IdempotencyConflict,
    IdempotencyKeyReuse,
)


class ConversationConflictError(Exception):
    """조회 이후 다른 요청이 대화를 변경한 경우"""

def create_conversation(
    connection: psycopg.Connection,
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
    title: str,
) -> dict:
    conversation_id = uuid4()

    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            INSERT INTO ai_conversations (
                id, member_id, organization_id, occupancy_version,
                complex_id, title,
                created_at, updated_at
            )
            VALUES (%s, %s, %s, %s, %s, %s, NOW(), NOW())
            RETURNING id, title, complex_id,
                      created_at, updated_at
            """,
            (
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
                complex_id,
                title,
            ),
        )

        return cursor.fetchone()


def create_conversation_once(
    connection: psycopg.Connection,
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
    title: str,
    request_key: UUID,
) -> dict:
    """동일한 요청 키로 대화방이 중복 생성되지 않도록 처리."""

    payload_hash = hashlib.sha256(
        json.dumps(
            [complex_id, title],
            ensure_ascii=False,
        ).encode("utf-8")
    ).hexdigest()

    identity = (
        member_id,
        organization_id,
        occupancy_version,
        request_key,
    )

    with connection.transaction(), connection.cursor(row_factory=dict_row) as cursor:

        # 1. 동일한 생성 요청의 중복 실행 방지
        cursor.execute(
            """
            INSERT INTO ai_message_requests (
                member_id,
                organization_id,
                occupancy_version,
                request_key,
                operation,
                payload_hash,
                status,
                response_body
            )
            VALUES (
                %s, %s, %s, %s,
                'CREATE', %s, 'COMPLETED', '{}'::jsonb
            )
            ON CONFLICT DO NOTHING
            RETURNING request_key
            """,
            (*identity, payload_hash),
        )

        inserted = cursor.fetchone()

        # 2. 이미 처리된 요청이면 기존 대화방 반환
        if inserted is None:
            cursor.execute(
                """
                SELECT payload_hash, conversation_id
                FROM ai_message_requests
                WHERE member_id = %s
                  AND organization_id = %s
                  AND occupancy_version = %s
                  AND request_key = %s
                  AND operation = 'CREATE'
                """,
                identity,
            )

            receipt = cursor.fetchone()

            if receipt is None:
                raise IdempotencyConflict()

            if receipt["payload_hash"] != payload_hash:
                raise IdempotencyKeyReuse()

            if receipt["conversation_id"] is None:
                raise IdempotencyConflict(
                    "Conversation was deleted"
                )

            conversation = get_conversation(
                connection,
                conversation_id=receipt["conversation_id"],
                member_id=member_id,
                organization_id=organization_id,
                occupancy_version=occupancy_version,
            )

            if (
                conversation is None
                or conversation["complex_id"] != complex_id
            ):
                raise IdempotencyConflict()

            conversation.pop("next_message_seq", None)

            return conversation

        # 3. 최초 요청이면 기존 대화 생성 함수 재사용
        conversation = create_conversation(
            connection,
            member_id=member_id,
            organization_id=organization_id,
            occupancy_version=occupancy_version,
            complex_id=complex_id,
            title=title,
        )

        # 4. 생성된 대화방과 멱등성 기록 연결
        cursor.execute(
            """
            UPDATE ai_message_requests
            SET conversation_id = %s,
                response_body = %s
            WHERE member_id = %s
              AND organization_id = %s
              AND occupancy_version = %s
              AND request_key = %s
              AND operation = 'CREATE'
            """,
            (
                conversation["id"],
                Jsonb({
                    "conversation_id": str(conversation["id"])
                }),
                *identity,
            ),
        )

        return conversation


def list_conversations(
    connection: psycopg.Connection,
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
) -> list[dict]:
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT id, title, complex_id,
                   created_at, updated_at
            FROM ai_conversations
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND complex_id IS NOT DISTINCT FROM %s
            ORDER BY updated_at DESC, id DESC
            """,
            (
                member_id,
                organization_id,
                occupancy_version,
                complex_id,
            ),
        )

        return cursor.fetchall()


def get_conversation(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
) -> dict | None:
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT id,
                   title,
                   complex_id,
                   created_at,
                   updated_at,
                   next_message_seq
            FROM ai_conversations
            WHERE id = %s
              AND member_id = %s
              AND organization_id = %s AND occupancy_version = %s
            """,
            (
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
            ),
        )

        return cursor.fetchone()


def get_messages(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
) -> list[dict]:
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT id,
                   conversation_id,
                   sequence_number,
                   role,
                   content,
                   sources,
                   created_at
            FROM ai_messages
            WHERE conversation_id = %s
            ORDER BY sequence_number ASC
            """,
            (conversation_id,),
        )

        return cursor.fetchall()


def save_message_pair(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    message: str,
    answer: str,
    sources: list[dict],
    expected_next_message_seq: int,
    request_key: UUID,
    owner_token: UUID,
) -> tuple[dict, dict]:

    with connection.transaction(), connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT owner_token, lease_until
            FROM ai_message_requests
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND operation = 'MESSAGE'
              AND request_key = %s
              AND status = 'PROCESSING'
            FOR UPDATE
            """,
            (member_id, organization_id, occupancy_version, request_key),
        )

        request = cursor.fetchone()

        if (
            request is None
            or request["owner_token"] != owner_token
        ):
            raise ConversationConflictError("Idempotency ownership changed")

        # PostgreSQL의 현재 시간 기준으로 처리 기한 검증
        cursor.execute(
            "SELECT clock_timestamp() AS current_time"
        )
        current_time = cursor.fetchone()["current_time"]

        if (
            request["lease_until"] is None
            or request["lease_until"] <= current_time
        ):
            raise ConversationConflictError("Idempotency lease expired")

        # FOR UPDATE : 선택된 대화 행에 배타적 행 잠금 획득
        cursor.execute(
            """
            SELECT id, next_message_seq
            FROM ai_conversations
            WHERE id = %s
              AND member_id = %s
              AND organization_id = %s AND occupancy_version = %s
            FOR UPDATE
            """,
            (
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
            ),
        )

        conversation = cursor.fetchone()

        if conversation is None:
            raise LookupError("Conversation not found")

        if conversation["next_message_seq"] != expected_next_message_seq:
            raise ConversationConflictError("Conversation changed during Agent execution")

        cursor.execute(
            """
            UPDATE ai_conversations
            SET next_message_seq = next_message_seq + 2
            WHERE id = %s RETURNING next_message_seq - 2 AS first_sequence
            """,
            (conversation_id,),
        )

        first_sequence = cursor.fetchone()["first_sequence"]

        cursor.execute(
            """
            INSERT INTO ai_messages (id, conversation_id, sequence_number, role, content, sources, created_at)
            VALUES (%s, %s, %s, 'user', %s, '[]'::json, NOW())
            RETURNING id, conversation_id, sequence_number, role, content, sources, created_at
            """,
            (
                uuid4(),
                conversation_id,
                first_sequence,
                message,
            ),
        )
        user_message = cursor.fetchone()

        cursor.execute(
            """
            INSERT INTO ai_messages (id, conversation_id, sequence_number, role, content, sources, created_at)
            VALUES (%s, %s, %s, 'assistant', %s, %s::json, NOW())
            RETURNING id, conversation_id, sequence_number, role, content, sources, created_at
            """,
            (
                uuid4(),
                conversation_id,
                first_sequence + 1,
                answer,
                json.dumps(sources, ensure_ascii=False),
            ),
        )
        assistant_message = cursor.fetchone()

        cursor.execute(
            """
            UPDATE ai_conversations
            SET updated_at = NOW()
            WHERE id = %s
            """,
            (conversation_id,),
        )

        response_body = jsonable_encoder({
            "user_message": user_message,
            "assistant_message": assistant_message,
        })

        cursor.execute(
            """
            UPDATE ai_message_requests
            SET status = 'COMPLETED',
                response_body = %s,
                owner_token = NULL,
                lease_until = NULL
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND operation = 'MESSAGE'
              AND request_key = %s
              AND owner_token = %s
              AND status = 'PROCESSING'
            """,
            (
                Jsonb(response_body),
                member_id,
                organization_id,
                occupancy_version,
                request_key,
                owner_token,
            ),
        )

        if cursor.rowcount != 1:
            raise ConversationConflictError("Idempotency completion failed")

    return user_message, assistant_message


def save_started_conversation(
    connection: psycopg.Connection,
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
    message: str,
    answer: str,
    sources: list[dict],
    request_key: UUID,
    owner_token: UUID,
) -> dict:
    """대화방, 메시지 쌍, 멱등성 완료를 원자적으로 저장."""

    # 채팅방 생성, 질문 저장, AI 답변 저장, 요청 완료 처리 중 하나라도 실패하면 전체 작업이 롤백
    with connection.transaction(), connection.cursor(row_factory=dict_row) as cursor:
        # 1. 요청 선점 소유권 확인
        cursor.execute(
            """
            SELECT owner_token, lease_until
            FROM ai_message_requests
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND operation = 'START'
              AND request_key = %s
              AND status = 'PROCESSING'
            FOR UPDATE
            """,
            (member_id, organization_id, occupancy_version, request_key),
        )

        request = cursor.fetchone()

        if (
            request is None
            or request["owner_token"] != owner_token
        ):
            raise ConversationConflictError(
                "Idempotency ownership changed"
            )

        # 2. 만료된 처리 실행의 저장 차단
        cursor.execute(
            "SELECT clock_timestamp() AS current_time"
        )
        now = cursor.fetchone()["current_time"]

        if (
            request["lease_until"] is None
            or request["lease_until"] <= now
        ):
            raise ConversationConflictError(
                "Idempotency lease expired"
            )

        # 3. 최초 채팅방 생성
        conversation_id = uuid4()

        cursor.execute(
            """
            INSERT INTO ai_conversations (
                id, member_id, organization_id, occupancy_version,
                complex_id, title, next_message_seq,
                created_at, updated_at
            )
            VALUES (
                %s, %s, %s, %s,
                %s, %s, 3,
                NOW(), NOW()
            )
            RETURNING id, title, complex_id,
                      created_at, updated_at
            """,
            (
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
                complex_id,
                message[:200],
            ),
        )

        conversation = cursor.fetchone()

        # 4. 첫 사용자 메시지 저장
        cursor.execute(
            """
            INSERT INTO ai_messages (
                id, conversation_id,
                sequence_number, role,
                content, sources, created_at
            )
            VALUES (
                %s, %s, 1, 'user',
                %s, '[]'::json, NOW()
            )
            RETURNING id, conversation_id,
                      sequence_number, role,
                      content, sources, created_at
            """,
            (uuid4(), conversation_id, message),
        )

        user_message = cursor.fetchone()

        # 5. 첫 AI 응답 저장
        cursor.execute(
            """
            INSERT INTO ai_messages (
                id, conversation_id,
                sequence_number, role,
                content, sources, created_at
            )
            VALUES (
                %s, %s, 2, 'assistant',
                %s, %s::json, NOW()
            )
            RETURNING id, conversation_id,
                      sequence_number, role,
                      content, sources, created_at
            """,
            (
                uuid4(),
                conversation_id,
                answer,
                json.dumps(sources, ensure_ascii=False),
            ),
        )

        assistant_message = cursor.fetchone()

        result = {
            "conversation": conversation,
            "user_message": user_message,
            "assistant_message": assistant_message,
        }

        # 6. 같은 트랜잭션에서 멱등성 완료
        cursor.execute(
            """
            UPDATE ai_message_requests
            SET status = 'COMPLETED',
                conversation_id = %s,
                response_body = %s,
                owner_token = NULL,
                lease_until = NULL
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND operation = 'START'
              AND request_key = %s
              AND owner_token = %s
              AND status = 'PROCESSING'
            """,
            (
                conversation_id,
                Jsonb(jsonable_encoder(result)),
                member_id,
                organization_id,
                occupancy_version,
                request_key,
                owner_token,
            ),
        )

        if cursor.rowcount != 1:
            raise ConversationConflictError(
                "Idempotency completion failed"
            )

        return result


def rename_conversation(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    title: str,
) -> dict | None:
    """소유권을 확인하면서 채팅방 제목을 변경한다."""

    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            UPDATE ai_conversations
            SET title = %s,
                updated_at = NOW()
            WHERE id = %s
              AND member_id = %s
              AND organization_id = %s AND occupancy_version = %s
            RETURNING
                id,
                title,
                complex_id,
                created_at,
                updated_at
            """,
            (
                title,
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
            ),
        )

        return cursor.fetchone()


def delete_conversation(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
) -> bool:
    with connection.cursor() as cursor:
        cursor.execute(
            """
            DELETE FROM ai_conversations
            WHERE id = %s
              AND member_id = %s
              AND organization_id = %s AND occupancy_version = %s
            """,
            (
                conversation_id,
                member_id,
                organization_id,
                occupancy_version,
            ),
        )

        return cursor.rowcount == 1

def get_recent_chat_messages(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    limit: int = 20,
    before_sequence: int | None = None,
) -> list[dict]:
    if not 1 <= limit <= 20:
        raise ValueError("Invalid history limit")

    if before_sequence is not None and before_sequence <= 0:
        raise ValueError("Invalid history sequence boundary")

    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT role, content, sources
            FROM (
                SELECT sequence_number, role, content, sources
                FROM ai_messages
                WHERE conversation_id = %s
                  AND (%s::bigint IS NULL OR sequence_number < %s)
                ORDER BY sequence_number DESC
                LIMIT %s
            ) AS recent
            ORDER BY sequence_number ASC
            """,
            (conversation_id, before_sequence, before_sequence, limit),
        )

        return cursor.fetchall()


def search_older_chat_messages(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    before_sequence: int,
    terms: list[str],
    after_sequence: int = 0,
    limit: int = 3,
) -> list[dict]:
    """Return complete older pairs matching literal keywords in the owned conversation."""
    if not 1 <= limit <= 10:
        raise ValueError("Invalid history search limit")
    if not terms:
        return []

    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            WITH matched AS (
                SELECT u.sequence_number
                FROM ai_messages AS u
                JOIN ai_messages AS a
                  ON a.conversation_id = u.conversation_id
                 AND a.sequence_number = u.sequence_number + 1
                 AND a.role = 'assistant'
                JOIN ai_conversations AS c ON c.id = u.conversation_id
                WHERE c.id = %s AND c.member_id = %s
                  AND c.organization_id = %s AND c.occupancy_version = %s
                  AND u.role = 'user'
                  AND a.sequence_number < %s
                  AND u.sequence_number > %s
                  AND EXISTS (
                      SELECT 1 FROM unnest(%s::text[]) AS term(value)
                      WHERE strpos(lower(u.content), term.value) > 0
                         OR strpos(lower(a.content), term.value) > 0
                  )
                ORDER BY u.sequence_number DESC
                LIMIT %s
            )
            SELECT m.role, m.content, m.sources, m.sequence_number
            FROM ai_messages AS m
            JOIN matched AS hit
              ON m.sequence_number IN (hit.sequence_number, hit.sequence_number + 1)
            WHERE m.conversation_id = %s
            ORDER BY m.sequence_number ASC
            """,
            (conversation_id, member_id, organization_id, occupancy_version, before_sequence,
             after_sequence, terms, limit, conversation_id),
        )
        return cursor.fetchall()


def get_older_summary_messages(
    connection: psycopg.Connection,
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    before_sequence: int,
) -> list[dict]:
    """Load a bounded window of complete older turns for summarization."""
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT role, content, sources, sequence_number
            FROM (
                SELECT m.role, m.content, m.sources, m.sequence_number
                FROM ai_messages AS m
                JOIN ai_conversations AS c ON c.id = m.conversation_id
                WHERE c.id = %s AND c.member_id = %s
                  AND c.organization_id = %s AND c.occupancy_version = %s AND m.sequence_number < %s
                ORDER BY m.sequence_number DESC
                LIMIT 40
            ) AS older
            ORDER BY sequence_number ASC
            """,
            (conversation_id, member_id, organization_id, occupancy_version, before_sequence),
        )
        return cursor.fetchall()
