"""Internal source verification only; no publisher is activated here."""
import hmac
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Header, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field

from app.core.config import get_settings
from app.db.connection import connect_database

router = APIRouter(prefix="/internal/notifications/documents", include_in_schema=False)
Id = Annotated[int, Field(strict=True, gt=0, le=9223372036854775807)]


class Check(BaseModel):
    model_config = ConfigDict(extra="forbid")
    resourceId: Id
    organizationId: Id
    complexId: Id | None
    locationId: None
    requesterMemberId: Id
    operationId: UUID


@router.post("/check", response_model=Check)
def check_document(
    request: Check,
    response: Response,
    authorization: Annotated[str | None, Header()] = None,
) -> Check:
    key = get_settings().ai_notification_internal_key
    if len(key) < 43 or not hmac.compare_digest(
        ("Bearer " + key).encode(), (authorization or "").encode()
    ):
        raise HTTPException(401)
    response.headers["Cache-Control"] = "no-store"
    with connect_database() as connection:
        row = connection.execute(
            """
            SELECT EXISTS (
                SELECT 1 FROM notification_index_proofs p
                JOIN rag_documents d ON d.id=p.document_id
                WHERE p.operation_id=%s AND d.id=%s
                  AND p.requester_member_id=%s AND d.organization_id=%s
                  AND d.complex_id IS NOT DISTINCT FROM %s AND d.is_active
                  AND EXISTS (SELECT 1 FROM rag_chunks c WHERE c.document_id=d.id
                    AND c.organization_id=d.organization_id
                    AND c.complex_id IS NOT DISTINCT FROM d.complex_id)
                  AND (d.visibility='COMPLEX' OR EXISTS (
                    SELECT 1 FROM rag_document_grants g
                    WHERE g.document_id=d.id AND g.member_id=p.requester_member_id))
            )
            """,
            (request.operationId, request.resourceId, request.requesterMemberId,
             request.organizationId, request.complexId),
        ).fetchone()
    if not row or not row[0]:
        raise HTTPException(404)
    return request
