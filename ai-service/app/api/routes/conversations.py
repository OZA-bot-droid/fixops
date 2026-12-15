from copy import deepcopy
from app.conversations.streaming import stream_agent_response, event, classify_stream_error
from app.conversations.stream_sessions import detached_stream_tasks
from uuid import UUID
import psycopg
from fastapi import APIRouter, Depends, Header, HTTPException, Query
from fastapi.responses import StreamingResponse
from starlette.concurrency import run_in_threadpool
from fastapi import APIRouter, Depends, Header, HTTPException, Query

from app.api.dependencies.authentication import (
    get_verified_access_token,
    require_verified_user,
)
from app.api.dependencies.authorization import (
    authorize_admin_permission,
    authorize_document_access,
    authorize_household_chat,
)
from app.conversations.access import (
    ASSET_READ,
    INVENTORY_READ,
    await_access_checks,
    effective_asset_access,
    effective_document_role,
    effective_inventory_access,
    get_allowed_document_ids,
    mask_inaccessible_messages,
    message_is_accessible,
    referenced_document_ids,
    require_asset_sources,
    require_document_sources,
    require_inventory_sources,
    resolve_workorder_access,
    workorder_sources_accessible,
)
from app.conversations.service import (
    send_conversation_message,
    start_conversation_message,
)
from app.db.connection import connect_database
from app.db.repositories import conversation_repository as repo
from app.schemas.auth import VerifiedUserContext
from app.schemas.conversation import (
    ConversationCreate,
    ConversationDetail,
    ConversationResponse,
    ConversationStartRequest,
    ConversationStartResponse,
    ConversationTitleUpdate,
    MessageCreate,
    SendMessageResponse,
)
from app.db.repositories.idempotency_repository import (
    IdempotencyKeyReuse,
    IdempotencyConflict,
    request_hash,
    load_completed_message_request,
)

from app.schemas.success import SuccessResponse, build_success_response

router = APIRouter(
    prefix="/ai/conversations",
    tags=["AI conversations"],
)


def require_owned_conversation(
    connection: psycopg.Connection,
    conversation_id: UUID,
    user: VerifiedUserContext,
) -> dict:
    conversation = repo.get_conversation(
        connection,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    return conversation


async def require_chat_scope(
    *,
    user: VerifiedUserContext,
    access_token: str,
    complex_id: int | None,
) -> None:
    """Member Service에 현재 활성 권한을 확인 및 역할에 따라 AI 채팅 접근권한을 검증"""

    if user.account_type == "HOUSEHOLD":
        await authorize_household_chat(user=user, complex_id=complex_id, access_token=access_token)
        return

    if user.role == "USER":
        # require_verified_user()에서 JWT와 조직 Membership 검증
        # USER는 일반 채팅만 이용하며 문서 인가는 수행하지 않는다.
        return

    if user.role == "ADMIN":
        await authorize_admin_permission(
            user=user, complex_id=complex_id, access_token=access_token,
            permission_code="AI_CHAT",
        )
        return

    if user.role == "TECHNICIAN":
        await authorize_document_access(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )
        return

    raise HTTPException(
        status_code=403,
        detail="Chat access denied",
    )


def load_owned_conversation(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
) -> dict | None:
    """현재 사용자와 세대 점유 범위에 속하는 대화방을 조회."""

    with connect_database() as connection:
        return repo.get_conversation(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            occupancy_version=occupancy_version,
        )


@router.post(
    "/start",
    response_model=SuccessResponse[ConversationStartResponse],
    status_code=201,
)
async def start_conversation(
    body: ConversationStartRequest,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    idempotency_key: UUID = Header(alias="Idempotency-Key"),
):
    # 1. Member Service에서 현재 조직·단지 권한 확인
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=body.complex_id,
    )

    # 2. 권한 확인 후 최초 메시지 처리
    result = await start_conversation_message(
        body=body,
        user=user,
        access_token=access_token,
        request_key=idempotency_key,
    )

    return build_success_response(result)


@router.post(
    "",
    response_model=SuccessResponse[ConversationResponse],
    status_code=201,
)
async def create_conversation(
    body: ConversationCreate,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    idempotency_key: UUID | None = Header(default=None, alias="Idempotency-Key")
):
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=body.complex_id,
    )

    # 2. DB 작업 동안만 연결 사용
    def create():
        with connect_database() as connection:
            params = {
                "member_id": user.member_id,
                "organization_id": user.organization_id,
                **user.occupancy_scope(),
                "complex_id": body.complex_id,
                "title": body.title,
            }

            # 기존 API 호출 방식도 유지
            if idempotency_key is None:
                return repo.create_conversation(connection, **params)

            return repo.create_conversation_once(
                connection,
                **params,
                request_key=idempotency_key,
            )

    try:
        result = await run_in_threadpool(create)

    except IdempotencyKeyReuse as exc:
        raise HTTPException(
            status_code=409,
            detail="IDEMPOTENCY_KEY_REUSE",
        ) from exc

    except IdempotencyConflict:
        raise HTTPException(
            status_code=409,
            detail="Conversation creation conflict",
        )

    if (
        user.account_type == "HOUSEHOLD"
        or user.role in ("ADMIN", "TECHNICIAN")
    ):
        await require_chat_scope(
            user=user,
            complex_id=body.complex_id,
            access_token=access_token,
        )

    return build_success_response(result)


@router.get(
    "",
    response_model=SuccessResponse[list[ConversationResponse]],
)
async def list_conversations(
    complex_id: int | None = Query(default=None, gt=0),
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=complex_id,
    )

    def fetch():
        with connect_database() as connection:
            return repo.list_conversations(
                connection,
                member_id=user.member_id,
                organization_id=user.organization_id,
                **user.occupancy_scope(),
                complex_id=complex_id,
            )

    result = await run_in_threadpool(fetch)

    if (
        user.account_type == "HOUSEHOLD"
        or user.role in ("ADMIN", "TECHNICIAN")
    ):
        await require_chat_scope(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )

    return build_success_response(result)


@router.get(
    "/{conversation_id}",
    response_model=SuccessResponse[ConversationDetail],
)
async def get_conversation_detail(
    conversation_id: UUID,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    # 1. 대화방 조회 후 즉시 연결 반환
    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    # 2. DB 연결을 보유하지 않은 상태에서 Member 인가
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    document_role = await effective_document_role(user, conversation['complex_id'], access_token)
    inventory_allowed = await effective_inventory_access(user, conversation['complex_id'], access_token)
    asset_allowed = await effective_asset_access(user, conversation['complex_id'], access_token)

    # 3. 메시지 및 문서 ACL 조회
    def fetch_detail():
        with connect_database() as connection:
            # 인가 대기 중 삭제되거나 변경되었는지 재확인
            current = require_owned_conversation(
                connection,
                conversation_id,
                user,
            )

            if current["complex_id"] != conversation["complex_id"]:
                raise HTTPException(
                    status_code=409,
                    detail="Conversation scope changed",
                )

            messages = repo.get_messages(
                connection,
                conversation_id=conversation_id,
            )

            document_ids = referenced_document_ids(messages)

            allowed_ids = get_allowed_document_ids(
                connection,
                document_ids=document_ids,
                member_id=user.member_id,
                organization_id=user.organization_id,
                complex_id=current["complex_id"],
                role=document_role,
                inventory_allowed=inventory_allowed, asset_allowed=asset_allowed,
            )

            return {**current, "messages": messages}, allowed_ids

    result, allowed_ids = await run_in_threadpool(
        fetch_detail
    )

    complex_id = conversation["complex_id"]

    # Asset 조회 권한 재검증
    if asset_allowed and not await effective_asset_access(
        user,
        complex_id,
        access_token,
    ):
        asset_allowed = False
        result, allowed_ids = await run_in_threadpool(
            fetch_detail
        )

    # Inventory 조회 권한 재검증
    if inventory_allowed and not await effective_inventory_access(
        user,
        complex_id,
        access_token,
    ):
        inventory_allowed = False
        result, allowed_ids = await run_in_threadpool(
            fetch_detail
        )

    # ADMIN 문서 조회 권한 재검증
    if (
        document_role == "ADMIN"
        and await effective_document_role(
            user,
            complex_id,
            access_token,
        ) != "ADMIN"
    ):
        document_role = "USER"
        result, allowed_ids = await run_in_threadpool(
            fetch_detail
        )

    # 기존 WorkOrder 및 Booking 답변의 내부 권한 의존성 수집
    sources = [
        source
        for message in result["messages"]
        if message["role"] == "assistant"
        for source in (
            message.get("sources")
            if isinstance(message.get("sources"), list)
            else []
        )
    ]

    decision = await resolve_workorder_access(
        user,
        complex_id,
        access_token,
        sources,
    )

    # 최종 응답 전달 전 현재 채팅 접근권한 확인
    await require_chat_scope(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
    )

    # 접근권한이 철회된 답변의 내용 및 Source 제거
    safe_messages = mask_inaccessible_messages(
        result["messages"],
        allowed_ids,
        workorder_access=decision,
    )

    return build_success_response({
        **result,
        "messages": safe_messages,
    })


@router.patch(
    "/{conversation_id}",
    response_model=SuccessResponse[ConversationResponse],
)
async def rename_conversation(
    conversation_id: UUID,
    body: ConversationTitleUpdate,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    # 1. 채팅방 소유권 검증
    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    # 2. Member Service로 현재 접근권한 검증
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    def rename():
        with connect_database() as connection:
            current = require_owned_conversation(
                connection,
                conversation_id,
                user,
            )

            if current["complex_id"] != conversation["complex_id"]:
                raise HTTPException(
                    status_code=409,
                    detail="Conversation scope changed",
                )

            result = repo.rename_conversation(
                connection,
                conversation_id=conversation_id,
                member_id=user.member_id,
                organization_id=user.organization_id,
                **user.occupancy_scope(),
                title=body.title,
            )

            return result

    updated = await run_in_threadpool(rename)

    if updated is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    if (
        user.account_type == "HOUSEHOLD"
        or user.role in ("ADMIN", "TECHNICIAN")
    ):
        await require_chat_scope(
            user=user,
            complex_id=conversation["complex_id"],
            access_token=access_token,
        )

    return build_success_response(updated)


@router.delete(
    "/{conversation_id}",
    status_code=204,
)
async def delete_conversation(
    conversation_id: UUID,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    # 1. 본인 소유의 대화방인지 확인
    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    # 2. 현재 조직·단지 권한 확인
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    def delete():
        with connect_database() as connection:
            current = require_owned_conversation(
                connection,
                conversation_id,
                user,
            )

            if current["complex_id"] != conversation["complex_id"]:
                raise HTTPException(
                    status_code=409,
                    detail="Conversation scope changed",
                )

            return repo.delete_conversation(
                connection,
                conversation_id=conversation_id,
                member_id=user.member_id,
                organization_id=user.organization_id,
                **user.occupancy_scope(),
            )

    deleted = await run_in_threadpool(delete)

    if not deleted:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )


@router.post(
    "/{conversation_id}/messages",
    response_model=SuccessResponse[SendMessageResponse],
    status_code=201,
)
async def send_message(
    conversation_id: UUID,
    body: MessageCreate,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    idempotency_key: UUID = Header(alias="Idempotency-Key"),
):
    # 1. 대화방 조회 후 DB 연결 반환
    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    result = await send_conversation_message(
        conversation_id=conversation_id,
        body=body,
        user=user,
        access_token=access_token,
        request_key=idempotency_key,
    )

    return build_success_response(result)


async def require_stream_document_access(user, complex_id, access_token, sources):
    """각 Chunk의 업무별 접근 권한 및 문서 ACL을 현재 상태로 검증"""

    if not sources:
        return

    # 독립적인 권한 검증을 병렬 실행하고 모든 검증 성공 이후에만 전달
    _, _, _, decision = await await_access_checks(
        require_inventory_sources(user, complex_id, access_token, sources),
        require_asset_sources(user, complex_id, access_token, sources),
        require_document_sources(user, complex_id, access_token, sources),
        resolve_workorder_access(user, complex_id, access_token, sources),
    )

    if not workorder_sources_accessible(sources, decision):
        raise HTTPException(status_code=403, detail="WorkOrder access denied")

    def check_acl():
        message = {"role": "assistant", "sources": sources}
        document_ids = referenced_document_ids([message])

        # 현재 검증을 통과한 실제 업무 의존성만 허용
        scope = {
            "document_ids": document_ids,
            "member_id": user.member_id,
            "organization_id": user.organization_id,
            "complex_id": complex_id,
            "role": user.role,
            "inventory_allowed": INVENTORY_READ in document_ids,
            "asset_allowed": ASSET_READ in document_ids,
        }

        if any(i > 0 for i in document_ids):
            with connect_database() as connection:
                allowed = get_allowed_document_ids(connection, **scope)
        else:
            allowed = get_allowed_document_ids(None, **scope)

        return message_is_accessible(message, allowed, workorder_access=decision)

    if not await run_in_threadpool(check_acl):
        raise HTTPException(
            status_code=403,
            detail="Document access changed",
        )


@router.post("/start/stream")
async def start_conversation_stream(
    body: ConversationStartRequest,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    idempotency_key: UUID = Header(alias="Idempotency-Key"),
):
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=body.complex_id,
    )

    dependencies = []
    sources_confirmed = False

    def remember_sources(sources):
        """답변에 사용된 접근 권한 의존성을 확정"""

        nonlocal sources_confirmed

        snapshot = deepcopy(sources)

        # 최종 답변 생성 이후 새로운 Source가 추가되는 것을 방지
        if sources_confirmed and dependencies != snapshot:
            raise HTTPException(
                status_code=403,
                detail="Answer sources changed",
            )

        dependencies[:] = snapshot
        sources_confirmed = True

    async def execute(on_event):
        return await start_conversation_message(
            body=body,
            user=user,
            access_token=access_token,
            request_key=idempotency_key,
            on_event=on_event,
            on_document_sources=remember_sources,
        )

    async def before_delivery():
        await require_chat_scope(user=user,complex_id=body.complex_id, access_token=access_token)
        await require_stream_document_access(user, body.complex_id, access_token, dependencies)

    return StreamingResponse(
        stream_agent_response(
            execute,
            before_delivery=before_delivery,
            buffer_events=True,
            detached_tasks=(
                detached_stream_tasks
                if user.account_type == "PERSONAL" and user.role in ("ADMIN", "TECHNICIAN")
                else None
            ),
            allow_verified_deltas=(
                user.account_type == "PERSONAL"
                and user.role in ("ADMIN", "TECHNICIAN")
            ),
        ),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache, no-transform",
            "X-Accel-Buffering": "no",
        },
    )


def _message_stream_key(user, conversation_id, request_key):
    return (user.member_id, user.organization_id, user.occupancy_version,
            conversation_id, request_key)


def _can_resume_stream(user):
    return user.account_type == "PERSONAL" and user.role in ("ADMIN", "TECHNICIAN")


async def _check_message_stream_delivery(user, access_token, conversation_id, complex_id, sources):
    current = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )
    if current is None or current["complex_id"] != complex_id:
        raise HTTPException(404, "Conversation not found")
    await require_chat_scope(user=user, complex_id=complex_id, access_token=access_token)
    await require_stream_document_access(user, complex_id, access_token, sources)


def _message_stream_response(stream):
    return StreamingResponse(
        stream, media_type="text/event-stream",
        headers={"Cache-Control": "no-cache, no-transform", "X-Accel-Buffering": "no"},
    )


@router.get("/{conversation_id}/messages/stream/{request_key}")
async def resume_message_stream(
    conversation_id: UUID,
    request_key: UUID,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    """Reconnect to an existing request without starting another Agent."""
    if not _can_resume_stream(user):
        raise HTTPException(403, "Chat stream resume denied")

    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )
    if conversation is None:
        raise HTTPException(404, "Conversation not found")
    complex_id = conversation["complex_id"]
    await require_chat_scope(user=user, complex_id=complex_id, access_token=access_token)

    session = detached_stream_tasks.get_session(
        _message_stream_key(user, conversation_id, request_key),
    )
    if session is not None and session.role != user.role:
        raise HTTPException(403, "Chat stream role changed")

    # The frontend reads authorized history before reconnecting. If the pair
    # was committed already, use the saved response instead of replaying deltas
    # or displaying a second copy of the pending question.
    result = await run_in_threadpool(
        load_completed_message_request,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
        conversation_id=conversation_id,
        request_key=request_key,
    )
    if session is not None and result is None:
        async def before_delivery():
            await _check_message_stream_delivery(
                user, access_token, conversation_id, complex_id, session.sources,
            )
        return _message_stream_response(
            session.subscribe(before_delivery, include_question=True),
        )

    # No active producer: only a completed DB request can be resumed.
    if not isinstance(result, dict) or not all(
        isinstance(result.get(name), dict) for name in ("user_message", "assistant_message")
    ):
        raise HTTPException(404, "AI stream not found")
    sources = result["assistant_message"].get("sources", [])
    if not isinstance(sources, list):
        raise HTTPException(403, "Invalid answer sources")

    async def before_saved_delivery():
        await _check_message_stream_delivery(
            user, access_token, conversation_id, complex_id, sources,
        )

    async def read_saved(_on_event):
        # Reuse the existing conversation history ACL and public Source filtering.
        detail = await get_conversation_detail(conversation_id, user, access_token)
        messages = {str(item["id"]): item for item in detail.data["messages"]}
        safe = {}
        for name, role in (("user_message", "user"), ("assistant_message", "assistant")):
            item = messages.get(str(result[name].get("id")))
            if item is None or item["role"] != role:
                raise HTTPException(404, "AI stream not found")
            safe[name] = item
        return SendMessageResponse.model_validate(safe).model_dump(mode="json")

    async def saved_stream():
        try:
            result = await read_saved(None)
            await before_saved_delivery()
            yield event("done", build_success_response(result).model_dump(mode="json"))
        except Exception as exc:
            yield event("error", classify_stream_error(exc))

    return _message_stream_response(saved_stream())


@router.post("/{conversation_id}/messages/stream")
async def send_message_stream(
    conversation_id: UUID,
    body: MessageCreate,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    idempotency_key: UUID = Header(alias="Idempotency-Key"),
):
    conversation = await run_in_threadpool(
        load_owned_conversation,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
    )

    if conversation is None:
        raise HTTPException(status_code=404, detail="Conversation not found")

    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    dependencies = []
    sources_confirmed = False

    def remember_sources(sources):
        """답변에 사용된 접근 권한 의존성을 확정"""

        nonlocal sources_confirmed

        snapshot = deepcopy(sources)

        # 최종 답변 생성 이후 새로운 Source가 추가되는 것을 방지
        if sources_confirmed and dependencies != snapshot:
            raise HTTPException(
                status_code=403,
                detail="Answer sources changed",
            )

        dependencies[:] = snapshot
        sources_confirmed = True

    async def execute(on_event):
        return await send_conversation_message(
            conversation_id=conversation_id,
            body=body,
            user=user,
            access_token=access_token,
            request_key=idempotency_key,
            on_event=on_event,
            on_document_sources=remember_sources,
        )

    async def before_delivery():
        await require_chat_scope(user=user, complex_id=conversation["complex_id"], access_token=access_token)
        await require_stream_document_access(user, conversation["complex_id"], access_token, dependencies)

    if _can_resume_stream(user):
        key = _message_stream_key(user, conversation_id, idempotency_key)
        payload_hash = request_hash(
            operation="MESSAGE", conversation_id=conversation_id,
            complex_id=conversation["complex_id"], message=body.message, top_k=body.top_k,
        )
        session = detached_stream_tasks.start_session(
            key, payload_hash, dependencies,
            lambda: stream_agent_response(
                execute, before_delivery=before_delivery, buffer_events=True,
                allow_verified_deltas=True,
            ),
            role=user.role,
            question=body.message,
        )

        async def check_subscriber():
            await _check_message_stream_delivery(
                user, access_token, conversation_id, conversation["complex_id"], session.sources,
            )

        return _message_stream_response(session.subscribe(check_subscriber))

    return _message_stream_response(stream_agent_response(
        execute, before_delivery=before_delivery, buffer_events=True,
    ))
