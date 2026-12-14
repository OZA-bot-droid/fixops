"""Internal AI outbox lease API, immutable proof and batched live document checks.
The Member relay publishes via its existing confirmed RabbitMQ connection.
No application caller, user access token, or public gateway route may use these APIs.
"""
import hmac
from datetime import datetime, timezone
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Header, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field
from app.core.config import get_settings
from app.db.connection import connect_database
from app.api.routes.notification_verification import Check, Id

router = APIRouter(prefix="/internal/notifications/documents", include_in_schema=False)
Auth = Annotated[str | None, Header()]

def authenticate(authorization: str | None) -> None:
    key = get_settings().ai_notification_internal_key
    if len(key)<43 or key.startswith("REPLACE_") or not hmac.compare_digest(("Bearer "+key).encode(),(authorization or "").encode()):
        raise HTTPException(401)

def utc(value):
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")

class EventCheck(Check):
    eventId: UUID
    occurredAt: str

# This predicate verifies immutable operation identity and current document access.
PROOF = """
    SELECT EXISTS (SELECT 1 FROM ai_notification_outbox o
      JOIN notification_index_proofs p ON p.operation_id=o.event_id AND p.document_id=o.document_id AND p.requester_member_id=o.requester_member_id
      JOIN rag_documents d ON d.id=o.document_id
      WHERE o.event_id=%s AND o.document_id=%s AND o.organization_id=%s AND o.complex_id IS NOT DISTINCT FROM %s
        AND o.requester_member_id=%s AND d.organization_id=o.organization_id AND d.complex_id IS NOT DISTINCT FROM o.complex_id
        AND p.indexed_at=o.occurred_at AND d.is_active AND EXISTS(SELECT 1 FROM rag_chunks c WHERE c.document_id=d.id
        AND c.organization_id=d.organization_id AND c.complex_id IS NOT DISTINCT FROM d.complex_id)
        AND (d.visibility='COMPLEX' OR EXISTS(SELECT 1 FROM rag_document_grants g WHERE g.document_id=d.id AND g.member_id=o.requester_member_id))
        {time_filter})
"""

@router.post("/event-check", response_model=EventCheck)
def event_check(request: EventCheck,response: Response,authorization: Auth=None):
    authenticate(authorization); response.headers["Cache-Control"]="no-store"
    try:
        if request.eventId!=request.operationId or not request.occurredAt.endswith("Z"):
            raise ValueError()
        time=datetime.fromisoformat(request.occurredAt.replace("Z","+00:00"))
    except (ValueError,TypeError):
        raise HTTPException(400) from None
    with connect_database() as c:
        row=c.execute(PROOF.format(time_filter="AND o.occurred_at=%s"),(request.eventId,request.resourceId,request.organizationId,request.complexId,request.requesterMemberId,time)).fetchone()
    if not row or not row[0]: raise HTTPException(404)
    return request

class Item(BaseModel):
    model_config=ConfigDict(extra="forbid")
    resourceId: Id
    operationId: UUID

class Batch(BaseModel):
    model_config=ConfigDict(extra="forbid")
    memberId: Id
    organizationId: Id
    complexId: Id | None
    items: Annotated[list[Item],Field(max_length=100)]

@router.post("/read-check-batch")
def batch_check(request: Batch,response: Response,authorization: Auth=None):
    authenticate(authorization); response.headers["Cache-Control"]="no-store"
    if len({(x.resourceId,x.operationId) for x in request.items})!=len(request.items): raise HTTPException(400)
    valid=[]
    with connect_database() as c:
        c.execute("SET LOCAL statement_timeout = '2500ms'")
        for item in request.items:
            row=c.execute(PROOF.format(time_filter=""),(item.operationId,item.resourceId,request.organizationId,request.complexId,request.memberId)).fetchone()
            if row and row[0]: valid.append(item.model_dump(mode="json"))
    return {"memberId":request.memberId,"organizationId":request.organizationId,"complexId":request.complexId,"verified":valid}

class Claim(BaseModel):
    model_config=ConfigDict(extra="forbid")
    limit: Annotated[int,Field(strict=True,ge=1,le=5)]=5

@router.post("/outbox/claim")
def claim_events(request: Claim,response: Response,authorization: Auth=None):
    authenticate(authorization); response.headers["Cache-Control"]="no-store"
    claim=uuid4()
    with connect_database() as c:
        rows=c.execute("""
        WITH due AS (SELECT event_id FROM ai_notification_outbox WHERE published_at IS NULL AND next_attempt_at<=now()
          ORDER BY next_attempt_at,occurred_at,event_id LIMIT %s FOR UPDATE SKIP LOCKED)
        UPDATE ai_notification_outbox o SET publish_claim=%s,next_attempt_at=now()+interval '60 seconds',attempt_count=attempt_count+1
        FROM due WHERE o.event_id=due.event_id
        RETURNING o.event_id,o.document_id,o.organization_id,o.complex_id,o.requester_member_id,o.occurred_at
        """,(request.limit,claim)).fetchall()
    return [{"eventId":str(r[0]),"resourceId":r[1],"organizationId":r[2],"complexId":r[3],"requesterMemberId":r[4],"occurredAt":utc(r[5]),"claimId":str(claim)} for r in rows]

class Ack(BaseModel):
    model_config=ConfigDict(extra="forbid")
    eventId: UUID
    claimId: UUID
    error: Literal["UNROUTABLE","BROKER_NACK","PUBLISH_FAILED","INTERRUPTED"] | None

@router.post("/outbox/finish")
def finish_event(request: Ack,response: Response,authorization: Auth=None):
    authenticate(authorization); response.headers["Cache-Control"]="no-store"
    with connect_database() as c:
        row=c.execute("""
        UPDATE ai_notification_outbox SET published_at=CASE WHEN CAST(%s AS text) IS NULL THEN now() ELSE published_at END,
          publish_claim=NULL,publish_error=%s WHERE event_id=%s AND publish_claim=%s AND published_at IS NULL RETURNING event_id
        """,(request.error,request.error,request.eventId,request.claimId)).fetchone()
    if row is None: raise HTTPException(409)
    return {"eventId":str(request.eventId)}
