
"""Internal AI notification outbox lease and source verification APIs."""

import hmac
from datetime import datetime, timezone
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Header, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field

from app.core.config import get_settings
from app.db.connection import connect_database
from app.api.routes.notification_verification import Check


router = APIRouter(
    prefix="/internal/notifications/documents",
    include_in_schema=False,
)

Auth = Annotated[str | None, Header()]


def authenticate(authorization: str | None) -> None:
    key = get_settings().ai_notification_internal_key

    if (
        not key
        or len(key) < 43
        or key.startswith("REPLACE_")
        or not hmac.compare_digest(
            ("Bearer " + key).encode(),
            (authorization or "").encode(),
        )
    ):
        raise HTTPException(401)


def utc(value):
    return (
        value.astimezone(timezone.utc)
        .isoformat()
        .replace("+00:00", "Z")
    )


class EventCheck(Check):
    eventId: UUID
    occurredAt: str


@router.post("/event-check", response_model=EventCheck)
def event_check(
    request: EventCheck,
    response: Response,
    authorization: Auth = None,
):
    authenticate(authorization)
    response.headers["Cache-Control"] = "no-store"

    try:
        if (
            request.eventId != request.operationId
            or not request.occurredAt.endswith("Z")
        ):
            raise ValueError()

        occurred_at = datetime.fromisoformat(
            request.occurredAt.replace("Z", "+00:00")
        )
    except (ValueError, TypeError):
        raise HTTPException(400) from None

    with connect_database() as connection:
        row = connection.execute(
            """
            SELECT EXISTS (
                SELECT 1
                FROM ai_notification_outbox o
                JOIN notification_index_proofs p
                  ON p.operation_id = o.event_id
                 AND p.document_id = o.document_id
                 AND p.requester_member_id = o.requester_member_id
                JOIN rag_documents d
                  ON d.id = o.document_id
                WHERE o.event_id = %s
                  AND o.document_id = %s
                  AND o.organization_id = %s
                  AND o.complex_id IS NOT DISTINCT FROM %s
                  AND o.requester_member_id = %s
                  AND o.occurred_at = %s
                  AND d.organization_id = o.organization_id
                  AND d.complex_id IS NOT DISTINCT FROM o.complex_id
                  AND p.indexed_at = o.occurred_at
                  AND d.is_active
                  AND EXISTS (
                      SELECT 1
                      FROM rag_chunks c
                      WHERE c.document_id = d.id
                        AND c.organization_id = d.organization_id
                        AND c.complex_id IS NOT DISTINCT FROM d.complex_id
                  )
                  AND (
                      d.visibility = 'COMPLEX'
                      OR EXISTS (
                          SELECT 1
                          FROM rag_document_grants g
                          WHERE g.document_id = d.id
                            AND g.member_id = o.requester_member_id
                      )
                  )
            )
            """,
            (
                request.eventId,
                request.resourceId,
                request.organizationId,
                request.complexId,
                request.requesterMemberId,
                occurred_at,
            ),
        ).fetchone()

    if not row or not row[0]:
        raise HTTPException(404)

    return request


class Claim(BaseModel):
    model_config = ConfigDict(extra="forbid")

    limit: Annotated[
        int, Field(strict=True, ge=1, le=5)
    ] = 5


@router.post("/outbox/claim")
def claim_events(
    request: Claim,
    response: Response,
    authorization: Auth = None,
):
    authenticate(authorization)
    response.headers["Cache-Control"] = "no-store"

    claim_id = uuid4()

    with connect_database() as connection:
        rows = connection.execute(
            """
            WITH due AS (
                SELECT event_id
                FROM ai_notification_outbox
                WHERE published_at IS NULL
                  AND next_attempt_at <= now()
                ORDER BY next_attempt_at, occurred_at, event_id
                LIMIT %s
                FOR UPDATE SKIP LOCKED
            )
            UPDATE ai_notification_outbox o
            SET publish_claim = %s,
                next_attempt_at = now() + interval '60 seconds',
                attempt_count = attempt_count + 1
            FROM due
            WHERE o.event_id = due.event_id
            RETURNING
                o.event_id,
                o.document_id,
                o.organization_id,
                o.complex_id,
                o.requester_member_id,
                o.occurred_at
            """,
            (request.limit, claim_id),
        ).fetchall()

    return [
        {
            "eventId": str(row[0]),
            "resourceId": row[1],
            "organizationId": row[2],
            "complexId": row[3],
            "requesterMemberId": row[4],
            "occurredAt": utc(row[5]),
            "claimId": str(claim_id),
        }
        for row in rows
    ]


class Ack(BaseModel):
    model_config = ConfigDict(extra="forbid")

    eventId: UUID
    claimId: UUID
    error: Literal[
        "UNROUTABLE",
        "BROKER_NACK",
        "PUBLISH_FAILED",
        "INTERRUPTED",
    ] | None


@router.post("/outbox/finish")
def finish_event(
    request: Ack,
    response: Response,
    authorization: Auth = None,
):
    authenticate(authorization)
    response.headers["Cache-Control"] = "no-store"

    with connect_database() as connection:
        row = connection.execute(
            """
            UPDATE ai_notification_outbox
            SET published_at = CASE
                    WHEN CAST(%s AS text) IS NULL THEN now()
                    ELSE published_at
                END,
                publish_claim = NULL,
                publish_error = %s
            WHERE event_id = %s
              AND publish_claim = %s
              AND published_at IS NULL
            RETURNING event_id
            """,
            (
                request.error,
                request.error,
                request.eventId,
                request.claimId,
            ),
        ).fetchone()

    if row is None:
        raise HTTPException(409)

    return {"eventId": str(request.eventId)}
