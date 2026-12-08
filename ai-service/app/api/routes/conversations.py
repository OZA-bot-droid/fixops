from uuid import UUID

from fastapi.responses import StreamingResponse
from app.conversations.streaming import stream_agent_response

import psycopg
from fastapi import APIRouter, Depends, Header, HTTPException, Query
from starlette.concurrency import run_in_threadpool

from app.schemas.success import SuccessResponse, build_success_response
from app.api.dependencies.authentication import (
    get_verified_access_token,
    require_verified_user,
)
from app.api.dependencies.authorization import authorize_document_access
from app.conversations.access import (
    get_allowed_document_ids,
    mask_inaccessible_messages,
    referenced_document_ids,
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

    if user.role == "USER":
        # require_verified_user()에서 JWT와 조직 Membership 검증
        # USER는 일반 채팅만 이용하며 문서 인가는 수행하지 않는다.
        return

    if user.role in ("ADMIN", "TECHNICIAN"):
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
) -> dict | None:
    with connect_database() as connection:
        return repo.get_conversation(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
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
):
    await require_chat_scope(
        user=user,
        access_token=access_token,
        complex_id=body.complex_id,
    )

    # 2. DB 작업 동안만 연결 사용
    def create():
        with connect_database() as connection:
            return repo.create_conversation(
                connection,
                member_id=user.member_id,
                organization_id=user.organization_id,
                complex_id=body.complex_id,
                title=body.title,
            )

    result = await run_in_threadpool(create)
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
                complex_id=complex_id,
            )

    result = await run_in_threadpool(fetch)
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
                role=user.role,
            )

            safe_messages = mask_inaccessible_messages(
                messages,
                allowed_ids,
            )

            return {
                **current,
                "messages": safe_messages,
            }

    result = await run_in_threadpool(fetch_detail)
    return build_success_response(result)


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
                title=body.title,
            )

            return result

    updated = await run_in_threadpool(rename)

    if updated is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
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

    async def execute(on_event):
        return await start_conversation_message(
            body=body, user=user, access_token=access_token,
            request_key=idempotency_key, on_event=on_event,
        )

    return StreamingResponse(
        stream_agent_response(execute),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache, no-transform", "X-Accel-Buffering": "no"},
    )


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
    )
    if conversation is None:
        raise HTTPException(status_code=404, detail="Conversation not found")

    await require_chat_scope(
        user=user, access_token=access_token,
        complex_id=conversation["complex_id"],
    )

    async def execute(on_event):
        return await send_conversation_message(
            conversation_id=conversation_id, body=body,
            user=user, access_token=access_token,
            request_key=idempotency_key, on_event=on_event,
        )

    return StreamingResponse(
        stream_agent_response(execute),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache, no-transform", "X-Accel-Buffering": "no"},
    )
