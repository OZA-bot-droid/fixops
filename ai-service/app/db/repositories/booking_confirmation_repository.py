"""예약 확인 요청 저장 및 원자적 1회 실행 선점."""
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb

from app.db.connection import connect_database


def create(*, proposal_id, user, complex_id, payload):
    with connect_database() as connection:
        with connection.cursor(row_factory=dict_row) as cursor:
            cursor.execute("""
                INSERT INTO ai_booking_confirmations
                    (id, member_id, organization_id, complex_id, role, payload, expires_at)
                VALUES (%s, %s, %s, %s, %s, %s, now() + interval '5 minutes')
                RETURNING expires_at
            """, (proposal_id, user.member_id, user.organization_id, complex_id,
                  user.role, Jsonb(payload)))
            return cursor.fetchone()["expires_at"]


def load(*, proposal_id, user, complex_id):
    with connect_database() as connection:
        with connection.cursor(row_factory=dict_row) as cursor:
            cursor.execute("""
                SELECT payload FROM ai_booking_confirmations
                WHERE id = %s AND member_id = %s AND organization_id = %s
                    AND complex_id IS NOT DISTINCT FROM %s AND role = %s
                    AND state = 'PENDING' AND expires_at > now()
            """, (proposal_id, user.member_id, user.organization_id, complex_id, user.role))
            return cursor.fetchone()


def claim(*, proposal_id, user, complex_id):
    # DB transaction이 commit된 이후에만 외부 변경 요청을 실행한다.
    with connect_database() as connection:
        cursor = connection.execute("""
            UPDATE ai_booking_confirmations SET state = 'CLAIMED'
            WHERE id = %s AND member_id = %s AND organization_id = %s
                AND complex_id IS NOT DISTINCT FROM %s AND role = %s
                AND state = 'PENDING' AND expires_at > now()
        """, (proposal_id, user.member_id, user.organization_id, complex_id, user.role))
        return cursor.rowcount == 1


def finish(*, proposal_id, state):
    if state not in ("SUCCEEDED", "FAILED", "UNKNOWN"):
        raise ValueError("Invalid terminal state")
    with connect_database() as connection:
        connection.execute("""
            UPDATE ai_booking_confirmations SET state = %s
            WHERE id = %s AND state = 'CLAIMED'
        """, (state, proposal_id))
