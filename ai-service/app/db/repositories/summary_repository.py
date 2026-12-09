"""Scoped persistence and optimistic concurrency for conversation summaries."""
from uuid import UUID

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb


def get_summary(connection: psycopg.Connection, *, conversation_id: UUID,
                member_id: int, organization_id: int, occupancy_version: int = 0) -> dict | None:
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """SELECT s.* FROM ai_conversation_summaries s
               JOIN ai_conversations c ON c.id = s.conversation_id
               WHERE c.id = %s AND c.member_id = %s AND c.organization_id = %s AND c.occupancy_version = %s""",
            (conversation_id, member_id, organization_id, occupancy_version),
        )
        return cursor.fetchone()


def save_summary(connection: psycopg.Connection, *, conversation_id: UUID,
                 member_id: int, organization_id: int, occupancy_version: int = 0, summary: str,
                 summarized_until_seq: int, sources: list[dict],
                 expected_version: int, expected_generation: UUID | None = None) -> bool:
    """Insert at version zero, otherwise update only the observed version."""
    if expected_version < 0 or summarized_until_seq <= 0 or not summary.strip():
        raise ValueError("Invalid summary state")
    if expected_version > 0 and expected_generation is None:
        raise ValueError("Expected summary generation is required")
    with connection.cursor() as cursor:
        if expected_version == 0:
            cursor.execute(
                """INSERT INTO ai_conversation_summaries
                   (conversation_id, summary, summarized_until_seq, sources)
                   SELECT id, %s, %s, %s FROM ai_conversations
                   WHERE id = %s AND member_id = %s AND organization_id = %s AND occupancy_version = %s
                     AND next_message_seq > %s
                   ON CONFLICT (conversation_id) DO NOTHING""",
                (summary, summarized_until_seq, Jsonb(sources), conversation_id,
                 member_id, organization_id, occupancy_version, summarized_until_seq),
            )
        else:
            cursor.execute(
                """UPDATE ai_conversation_summaries s
                   SET summary = %s, summarized_until_seq = %s, sources = %s,
                       version = s.version + 1, updated_at = now()
                   FROM ai_conversations c
                   WHERE c.id = s.conversation_id AND c.id = %s
                     AND c.member_id = %s AND c.organization_id = %s AND c.occupancy_version = %s
                     AND s.version = %s AND s.generation = %s AND s.summarized_until_seq < %s
                     AND c.next_message_seq > %s""",
                (summary, summarized_until_seq, Jsonb(sources), conversation_id,
                 member_id, organization_id, occupancy_version, expected_version, expected_generation,
                 summarized_until_seq, summarized_until_seq),
            )
        return cursor.rowcount == 1


def delete_summary(connection: psycopg.Connection, *, conversation_id: UUID,
                   member_id: int, organization_id: int, occupancy_version: int = 0, expected_version: int,
                   expected_generation: UUID) -> bool:
    with connection.cursor() as cursor:
        cursor.execute(
            """DELETE FROM ai_conversation_summaries s USING ai_conversations c
               WHERE c.id = s.conversation_id AND c.id = %s
                 AND c.member_id = %s AND c.organization_id = %s AND c.occupancy_version = %s AND s.version = %s AND s.generation = %s""",
            (conversation_id, member_id, organization_id, occupancy_version, expected_version, expected_generation),
        )
        return cursor.rowcount == 1
