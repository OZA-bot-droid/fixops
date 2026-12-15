"""AI 메시지 요청의 멱등성 상태 관리."""

import hashlib
import json
from uuid import UUID, uuid4

from psycopg.rows import dict_row

from app.db.connection import connect_database


class IdempotencyConflict(Exception):
    pass


class IdempotencyKeyReuse(Exception):
    pass


# 요청 내용이 동일한지 검증하기 위한 해시 생성
def request_hash(
    *,
    operation: str,
    conversation_id: UUID | None,
    complex_id: int | None,
    message: str,
    top_k: int,
) -> str:
    """요청의 의미가 같은지 비교할 SHA-256 해시 생성."""
    payload = {
        "operation": operation,
        "conversation_id": str(conversation_id)
        if conversation_id else None,
        "complex_id": complex_id,
        "message": message,
        "top_k": top_k,
    }

    raw = json.dumps(
        payload,
        sort_keys=True,
        ensure_ascii=False,
        separators=(",", ":"),
    )

    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


# 요청 선점 또는 완료된 결과 반환
def claim_request(
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    operation: str,
    request_key: UUID,
    payload_hash: str,
    conversation_id: UUID | None,
) -> tuple[UUID | None, dict | None]:
    """새 요청을 선점하거나 완료된 기존 결과를 반환."""

    token = uuid4()

    with connect_database() as connection, connection.transaction():
        with connection.cursor(row_factory=dict_row) as cursor:
            cursor.execute(
                """
                INSERT INTO ai_message_requests (
                    member_id, organization_id, occupancy_version,
                    operation, request_key,
                    payload_hash, conversation_id,
                    status, owner_token, lease_until
                )
                VALUES (
                    %s, %s, %s, %s, %s, %s, %s,
                    'PROCESSING', %s,
                    NOW() + INTERVAL '240 seconds'
                )
                ON CONFLICT DO NOTHING
                RETURNING owner_token
                """,
                (
                    member_id, organization_id, occupancy_version,
                    operation, request_key,
                    payload_hash, conversation_id,
                    token,
                ),
            )

            inserted = cursor.fetchone()

            if inserted:
                return token, None

            cursor.execute(
                """
                SELECT payload_hash, status,
                       response_body, lease_until
                FROM ai_message_requests
                WHERE member_id = %s
                  AND organization_id = %s AND occupancy_version = %s
                  AND operation = %s
                  AND request_key = %s
                FOR UPDATE
                """,
                (
                    member_id, organization_id, occupancy_version,
                    operation, request_key,
                ),
            )

            row = cursor.fetchone()

            if row is None:
                raise IdempotencyConflict()

            if row["payload_hash"] != payload_hash:
                raise IdempotencyKeyReuse()

            if row["status"] == "COMPLETED":
                if row["response_body"] == {"conversation_deleted": True}:
                    raise IdempotencyConflict("Conversation was deleted")
                return None, row["response_body"]

            cursor.execute(
                """
                UPDATE ai_message_requests
                SET owner_token = %s,
                    lease_until =
                        NOW() + INTERVAL '240 seconds'
                WHERE member_id = %s
                  AND organization_id = %s AND occupancy_version = %s
                  AND operation = %s
                  AND request_key = %s
                  AND status = 'PROCESSING'
                  AND lease_until < NOW()
                """,
                (
                    token, member_id, organization_id, occupancy_version,
                    operation, request_key,
                ),
            )

            if cursor.rowcount != 1:
                raise IdempotencyConflict()

            return token, None


# 실패한 실행의 미완료 요청 정리
def release_request(
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    operation: str,
    request_key: UUID,
    owner_token: UUID,
) -> None:
    """실패한 실행이 소유한 미완료 요청만 제거."""

    with connect_database() as connection:
        connection.execute(
            """
            DELETE FROM ai_message_requests
            WHERE member_id = %s
              AND organization_id = %s AND occupancy_version = %s
              AND operation = %s
              AND request_key = %s
              AND owner_token = %s
              AND status = 'PROCESSING'
            """,
            (
                member_id, organization_id, occupancy_version,
                operation, request_key, owner_token,
            ),
        )


def renew_request(
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    operation: str,
    request_key: UUID,
    owner_token: UUID,
) -> bool:
    """Extend only a still-valid lease owned by this execution."""
    with connect_database() as connection:
        cursor = connection.execute(
            """
            UPDATE ai_message_requests
            SET lease_until = clock_timestamp() + INTERVAL '240 seconds'
            WHERE member_id = %s AND organization_id = %s AND occupancy_version = %s
              AND operation = %s AND request_key = %s
              AND owner_token = %s AND status = 'PROCESSING'
              AND lease_until > clock_timestamp()
            """,
            (member_id, organization_id, occupancy_version, operation, request_key, owner_token),
        )
        return cursor.rowcount == 1


def load_completed_message_request(
    *,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    conversation_id: UUID,
    request_key: UUID,
) -> dict | None:
    """Read only a completed MESSAGE; never claim or restart a missing request."""
    with connect_database() as connection:
        with connection.cursor(row_factory=dict_row) as cursor:
            cursor.execute(
                """
                SELECT response_body
                FROM ai_message_requests
                WHERE member_id = %s AND organization_id = %s
                  AND occupancy_version = %s AND conversation_id = %s
                  AND operation = 'MESSAGE' AND request_key = %s
                  AND status = 'COMPLETED'
                """,
                (member_id, organization_id, occupancy_version, conversation_id, request_key),
            )
            row = cursor.fetchone()
            return row["response_body"] if row else None
