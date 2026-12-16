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


class ReadItem(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)
    resourceId: Id
    operationId: UUID


class ReadBatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    memberId: Id
    organizationId: Id
    complexId: Id | None
    items: Annotated[list[ReadItem], Field(min_length=1, max_length=100)]


class ReadResult(BaseModel):
    memberId: Id
    organizationId: Id
    complexId: Id | None
    verified: list[ReadItem]
    resourceNames: dict[str, str]


@router.post("/read-check-batch", response_model=ReadResult)
def read_document_notifications(
    request: ReadBatch,
    response: Response,
    authorization: Annotated[str | None, Header()] = None,
) -> ReadResult:
    # Existing Member caller verifies live recipient/session/AI_DOCUMENT_READ.
    # The source independently checks the exact operation and current document ACL.
    key = get_settings().ai_notification_internal_key
    if not key or len(key) < 43 or key.startswith("REPLACE_") or not hmac.compare_digest(
        ("Bearer " + key).encode(), (authorization or "").encode()
    ):
        raise HTTPException(401)
    if len(set(request.items)) != len(request.items):
        raise HTTPException(400, "INVALID_NOTIFICATION_BATCH")
    response.headers["Cache-Control"] = "no-store"
    with connect_database() as connection:
        rows = connection.execute(
            """
            WITH requested AS (
                SELECT * FROM unnest(%s::bigint[], %s::uuid[]) AS q(resource_id, operation_id)
            )
            SELECT q.resource_id,q.operation_id,d.filename
            FROM requested q
            JOIN notification_index_proofs p ON p.operation_id=q.operation_id AND p.document_id=q.resource_id
            JOIN rag_documents d ON d.id=p.document_id
            WHERE p.requester_member_id=%s AND d.organization_id=%s
              AND d.complex_id IS NOT DISTINCT FROM %s AND d.is_active
              AND EXISTS (SELECT 1 FROM rag_chunks c WHERE c.document_id=d.id
                AND c.organization_id=d.organization_id
                AND c.complex_id IS NOT DISTINCT FROM d.complex_id)
              AND (d.visibility='COMPLEX' OR EXISTS (
                SELECT 1 FROM rag_document_grants g
                WHERE g.document_id=d.id AND g.member_id=p.requester_member_id))
            """,
            ([item.resourceId for item in request.items],
             [item.operationId for item in request.items], request.memberId,
             request.organizationId, request.complexId),
        ).fetchall()
    admitted = {(item.resourceId, item.operationId): item for item in request.items}
    names: dict[str, str] = {}
    found: set[ReadItem] = set()
    for resource_id, operation_id, filename in rows:
        item = admitted.get((resource_id, operation_id))
        if item is None:
            continue
        found.add(item)
        if isinstance(filename, str) and filename.strip() and len(filename) <= 500:
            names[str(resource_id)] = filename
    return ReadResult(memberId=request.memberId, organizationId=request.organizationId,
                      complexId=request.complexId, verified=[item for item in request.items if item in found],
                      resourceNames=names)
