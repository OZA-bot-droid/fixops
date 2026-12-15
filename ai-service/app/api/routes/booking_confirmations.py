"""명시적인 UI 확인을 거친 예약만 실행하는 별도 API"""
import logging
import time
from datetime import date
from typing import Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from app.agent.tools.mcp_tool_executor import build_mcp_headers
from app.api.dependencies.authentication import get_verified_access_token, require_verified_user
from app.api.routes.conversations import require_chat_scope
from app.core.config import get_settings
from app.db.repositories import booking_confirmation_repository as repo
from app.integrations.booking_authorization import authorize_booking_availability
from app.integrations.booking_command_client import (
    execute_confirmed_booking, get_confirmation_target,
)
from app.integrations.booking_confirmation import (
    cancel_schedule_hash, canonical_instant, create_schedule_hash,
    decode_confirmation_key, normalize_reason, sign_confirmation,
)
from app.integrations.mcp_client import invoke_tool
from app.schemas.auth import VerifiedUserContext
from app.schemas.success import build_success_response

router = APIRouter(prefix="/ai/booking-confirmations", tags=["AI booking confirmations"])
logger = logging.getLogger(__name__)
MAX_ID = 2**63 - 1


class Scope(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    complex_id: int | None = Field(default=None, gt=0, le=MAX_ID)


class SlotsRequest(Scope):
    work_order_id: str = Field(pattern=r"^[1-9][0-9]{0,18}$")
    date: str = Field(pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")


class PrepareRequest(Scope):
    operation: Literal["create_schedule", "cancel_schedule"]
    work_order_id: str | None = Field(default=None, pattern=r"^[1-9][0-9]{0,18}$")
    schedule_id: str | None = Field(default=None, pattern=r"^[1-9][0-9]{0,18}$")
    date: str | None = Field(default=None, pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    start_at: str | None = Field(default=None, max_length=40)
    reason: str | None = Field(default=None, max_length=1000)


class ConfirmRequest(Scope):
    confirmed: Literal[True]


def enabled(user):
    settings = get_settings()

    if (user.account_type != "PERSONAL"
        or user.role not in ("ADMIN", "TECHNICIAN")
        or not settings.mcp_tools_enabled
        or not settings.booking_tools_enabled
        or not settings.booking_confirmation_enabled
    ):
        return False

    try:
        decode_confirmation_key(settings.workorder_grpc_confirmation_key)
    except ValueError:
        return False

    return True


async def authorized(user, access_token, complex_id):
    if not enabled(user):
        raise HTTPException(403, "Booking confirmation unavailable")

    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=complex_id,
    )

    return build_mcp_headers(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        service_key=get_settings().mcp_service_key,
    )


def positive_id(value):
    if type(value) is not int or not 0 < value <= MAX_ID:
        raise ValueError("Invalid booking identifier")
    return value


def input_id(value):
    try:
        return positive_id(int(value))
    except (ValueError, TypeError):
        raise HTTPException(422, "Invalid booking identifier") from None


def valid_date(value):
    try:
        return date.fromisoformat(value).isoformat()
    except (ValueError, TypeError):
        raise HTTPException(422, "Invalid booking date") from None


def clean_reason(value):
    try:
        return normalize_reason(value)
    except (ValueError, UnicodeError):
        raise HTTPException(422, "Invalid booking reason") from None


def valid_instant(value):
    try:
        return canonical_instant(value)
    except (ValueError, TypeError):
        raise HTTPException(422, "Invalid booking timestamp") from None


def success(data, response):
    response.headers["Cache-Control"] = "no-store"
    return build_success_response(data)


async def available(
    user,
    token,
    complex_id,
    headers,
    work_order_id,
    day
):
    await authorize_booking_availability(
        user=user,
        complex_id=complex_id,
        access_token=token,
        work_order_ids=[work_order_id],
    )

    result = await invoke_tool(
        "get_available_slots",
        {
            "workOrderId": work_order_id,
            "date": day
        },
        headers=headers
    )

    if result.get("ok") is not True:
        raise HTTPException(409, "Booking availability could not be verified")

    await authorize_booking_availability(
        user=user,
        complex_id=complex_id,
        access_token=token,
        work_order_ids=[work_order_id],
    )

    return result["data"]


def schedule_from(
    payload,
    *,
    user,
    complex_id,
    expected_id=None
):
    if payload.get("ok") is not True:
        raise ValueError("Booking query failed")

    data = payload["data"]
    item = data["schedule"]
    meta = payload["meta"]
    schedule_id = positive_id(item["scheduleId"])
    positive_id(item["workOrderId"])

    if (positive_id(item["organizationId"]) != user.organization_id
        or item["complexId"] != complex_id
        or meta["sourceService"] != "workorder"
        or positive_id(meta["organizationId"]) != user.organization_id
        or meta["complexId"] != complex_id
        or meta["visibility"] != ("complex" if complex_id is not None else "organization")
        or meta["resourceId"] != str(schedule_id)
        or (expected_id is not None and schedule_id != expected_id)
        or item["status"] not in (
            "PENDING", "COUNTER_PROPOSED", "CONFIRMED", "REJECTED",
            "CANCELLED", "COMPLETED", "EXPIRED")
        or type(item["canCancel"]) is not bool
    ):
        raise ValueError("Booking scope or result mismatch")

    start, end = canonical_instant(item["startAt"]), canonical_instant(item["endAt"])
    create_schedule_hash(item["workOrderId"], start, end)

    return {
        "scheduleId": schedule_id,
        "workOrderId": item["workOrderId"],
        "startAt": start,
        "endAt": end,
        "status": item["status"],
        "canCancel": item["canCancel"]
    }


async def cancellation_target(
    schedule_id,
    *,
    headers,
    user,
    complex_id
):
    try:
        result = await get_confirmation_target(schedule_id, headers=headers)
        item = schedule_from(
            result,
            user=user,
            complex_id=complex_id,
            expected_id=schedule_id
        )

    except Exception:
        raise HTTPException(403, "Cancellation target unavailable") from None

    if not item["canCancel"]:
        raise HTTPException(409, "Schedule cannot be cancelled")

    return item


def select_slot(data, start):

    for slot in data["slots"]:
        if canonical_instant(slot["startAt"]) == start:
            return canonical_instant(slot["endAt"])

    raise HTTPException(409, "Selected slot is no longer available")


@router.get("/status")
async def status(response: Response, user: VerifiedUserContext = Depends(require_verified_user)):
    return success({"enabled": enabled(user)}, response)


@router.post("/slots")
async def slots(
    body: SlotsRequest,
    response: Response,
    user: VerifiedUserContext = Depends(require_verified_user),
    token: str = Depends(get_verified_access_token)
):
    headers = await authorized(user, token, body.complex_id)
    data = await available(
        user,
        token,
        body.complex_id,
        headers,
        input_id(body.work_order_id),
        valid_date(body.date)
    )

    await require_chat_scope(user=user, access_token=token, complex_id=body.complex_id)

    return success({"slots": data["slots"], "timeZone": data["timeZone"]}, response)


@router.post("/prepare")
async def prepare(
    body: PrepareRequest,
    response: Response,
    user: VerifiedUserContext = Depends(require_verified_user),
    token: str = Depends(get_verified_access_token),
):

    headers = await authorized(user, token, body.complex_id)
    reason = clean_reason(body.reason)

    if body.operation == "create_schedule":
        if body.schedule_id is not None:
            raise HTTPException(422, "Unexpected schedule identifier")

        work_order_id, day = input_id(body.work_order_id), valid_date(body.date)
        start = valid_instant(body.start_at)
        data = await available(user, token, body.complex_id, headers, work_order_id, day)
        end = select_slot(data, start)

        payload = {
            "operation": body.operation,
            "workOrderId": work_order_id,
            "date": day,
            "startAt": start,
            "endAt": end,
            "reason": reason,
        }

    else:
        if any(v is not None for v in (body.work_order_id, body.date, body.start_at)) or not reason:
            raise HTTPException(422, "Invalid cancellation input")

        schedule_id = input_id(body.schedule_id)
        item = await cancellation_target(
            schedule_id,
            headers=headers,
            user=user,
            complex_id=body.complex_id
        )

        payload = {
            "operation": body.operation,
            **item,
            "reason": reason
        }

    await require_chat_scope(
        user=user,
        access_token=token,
        complex_id=body.complex_id
    )

    proposal_id = uuid4()
    expires_at = await run_in_threadpool(
        repo.create,
        proposal_id=proposal_id,
        user=user,
        complex_id=body.complex_id,
        payload=payload,
    )

    return success(
        {
            "proposalId": str(proposal_id),
            "expiresAt": expires_at,
            **public_payload(payload)
        },
        response
    )


def public_payload(payload):
    # Java int64 식별자를 JavaScript Number로 변환하지 않는다.
    return {
        key: str(value)
            if key in ("scheduleId", "workOrderId") else value
            for key, value in payload.items()
    }


def command_arguments(payload, user, complex_id, proposal_id):
    operation = payload["operation"]

    if operation == "create_schedule":

        fields = {key: payload[key] for key in ("workOrderId", "startAt", "endAt", "reason")}
        resource = fields["workOrderId"]

        digest = create_schedule_hash(
            resource,
            fields["startAt"],
            fields["endAt"],
            fields["reason"],
        )

        operation_name = "CREATE_SCHEDULE"

    else:
        fields = {key: payload[key] for key in ("scheduleId", "reason")}
        resource = fields["scheduleId"]

        digest = cancel_schedule_hash(resource, fields["reason"])
        operation_name = "CANCEL_SCHEDULE"

    key = str(proposal_id)
    confirmation = sign_confirmation(
        signing_key=decode_confirmation_key(get_settings().workorder_grpc_confirmation_key),
        operation=operation_name,
        actor_id=user.member_id,
        organization_id=user.organization_id,
        complex_id=complex_id,
        resource_id=resource,
        idempotency_key=key,
        request_hash=digest,
        now_seconds=int(time.time()),
    )

    return {"operation": operation, **fields, "idempotencyKey": key,
            "confirmationToken": confirmation}


def verify_receipt(
    result,
    payload,
    user,
    complex_id
):
    item = schedule_from(
        result,
        user=user,
        complex_id=complex_id,
        expected_id=payload.get("scheduleId"),
    )
    canonical_instant(result["data"]["processedAt"])

    if result["meta"]["operation"] != "BOOKING_WRITE":
        raise ValueError("Invalid booking receipt operation")
    if item["workOrderId"] != payload["workOrderId"]:
        raise ValueError("Booking receipt work order mismatch")

    if payload["operation"] == "create_schedule":
        if (item["startAt"], item["endAt"]) != (
            payload["startAt"], payload["endAt"]
        ):
            raise ValueError("Booking receipt slot mismatch")

        if item["status"] != "CONFIRMED":
            raise ValueError("Booking not confirmed")

    return public_payload(item)


@router.post("/{proposal_id}/confirm")
async def confirm(proposal_id: UUID, body: ConfirmRequest, response: Response,
                  user: VerifiedUserContext = Depends(require_verified_user),
                  token: str = Depends(get_verified_access_token)):
    headers = await authorized(user, token, body.complex_id)
    scope = dict(proposal_id=proposal_id, user=user, complex_id=body.complex_id)
    row = await run_in_threadpool(repo.load, **scope)
    if row is None:
        raise HTTPException(409, "Confirmation expired or already used")
    payload = row["payload"]
    if payload["operation"] == "create_schedule":
        data = await available(user, token, body.complex_id, headers,
                               payload["workOrderId"], payload["date"])
        if select_slot(data, payload["startAt"]) != payload["endAt"]:
            raise HTTPException(409, "Slot changed; prepare a new confirmation")
    else:
        item = await cancellation_target(
            payload["scheduleId"], headers=headers, user=user, complex_id=body.complex_id)
        if any(item[key] != payload[key] for key in item):
            raise HTTPException(409, "Schedule changed; prepare a new confirmation")
    await require_chat_scope(user=user, access_token=token, complex_id=body.complex_id)
    arguments = command_arguments(payload, user, body.complex_id, proposal_id)
    if not await run_in_threadpool(repo.claim, **scope):
        raise HTTPException(409, "Confirmation expired or already used")
    # 선점 이후 실패/timeout은 동일 요청을 재실행하지 않는다.
    try:
        result = await execute_confirmed_booking(arguments, headers=headers)
        if result["ok"] is False:
            # 서버가 실행 여부를 명확히 보장하지 않으면 결과 불명으로 처리한다.
            state = "UNKNOWN" if result.get("outcomeUnknown") is not False else "FAILED"
            await run_in_threadpool(repo.finish, proposal_id=proposal_id, state=state)
            return success({"state": state}, response)
        receipt = verify_receipt(result, payload, user, body.complex_id)
        await run_in_threadpool(repo.finish, proposal_id=proposal_id, state="SUCCEEDED")
    except Exception as exc:
        logger.warning("Booking confirmation result unknown: %s", type(exc).__name__)
        await run_in_threadpool(repo.finish, proposal_id=proposal_id, state="UNKNOWN")
        return success({"state": "UNKNOWN"}, response)
    await require_chat_scope(user=user, access_token=token, complex_id=body.complex_id)
    return success({"state": "SUCCEEDED", "receipt": receipt}, response)
