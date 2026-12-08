"""대화 조회, Agent 실행, 메시지 저장을 조율한다."""

import asyncio
import logging
import anyio
from uuid import UUID

from fastapi import HTTPException
from starlette.concurrency import run_in_threadpool

from app.agent.service import run_chat
from app.api.dependencies.authorization import authorize_document_access
from app.agent.tools.document_tools import create_document_tools
from app.agent.tools.inventory_tools import create_inventory_tools
from app.conversations.access import (
    filter_history_messages,
    inherited_access_dependencies,
    get_allowed_document_ids,
    mask_cached_response,
    message_is_accessible,
    referenced_document_ids,
)
from app.conversations.history import (
    allocate_history_budget,
    selected_history_sources,
    build_conversation_history,
    count_history_tokens,
    history_search_terms,
    trim_history_by_tokens,
)
from app.conversations.summarizer import build_older_summary_with_messages
from app.conversations.incremental_summary import load_or_refresh_summary
from app.core.config import get_settings
from app.db.connection import connect_database
from app.db.repositories import conversation_repository as repo
from app.db.repositories.conversation_repository import ConversationConflictError
from app.db.repositories.idempotency_repository import (
    IdempotencyConflict,
    IdempotencyKeyReuse,
    claim_request,
    release_request,
    renew_request,
    request_hash,
)
from app.schemas.auth import VerifiedUserContext
from app.schemas.conversation import ConversationStartRequest, MessageCreate

logger = logging.getLogger(__name__)


async def _claim_request_safely(**kwargs):
    claim_task = asyncio.create_task(
        run_in_threadpool(claim_request, **kwargs)
    )

    try:
        return await asyncio.shield(claim_task)

    except asyncio.CancelledError:
        with anyio.CancelScope(shield=True):
            try:
                owner_token, _ = await asyncio.shield(claim_task)

                if owner_token is not None:
                    await run_in_threadpool(
                        release_request,
                        member_id=kwargs["member_id"],
                        organization_id=kwargs["organization_id"],
                        operation=kwargs["operation"],
                        request_key=kwargs["request_key"],
                        owner_token=owner_token,
                    )

            except Exception as log_error:
                logger.error("Failed to clean up cancelled idempotency claim: error_type=%s", type(log_error).__name__)

        raise


async def _maintain_request_lease(**identity) -> None:
    """Refresh a processing lease without holding a database connection."""
    while True:
        await asyncio.sleep(60)
        try:
            if not await run_in_threadpool(renew_request, **identity):
                return
        except Exception as log_error:
            logger.error("Failed to renew idempotency lease: error_type=%s", type(log_error).__name__)
            # Retry on the next interval; final persistence still checks ownership.


async def _stop_lease_task(task: asyncio.Task) -> None:
    task.cancel()
    with anyio.CancelScope(shield=True):
        await asyncio.gather(task, return_exceptions=True)


# 대화 소유권과 최근 메시지를 한 연결로 조회
def _load_conversation_context(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    role: str,
) -> tuple[dict | None, list[dict]]:
    """대화방 소유권과 이전 메시지를 조회한다."""

    with connect_database() as connection:
        conversation = repo.get_conversation(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
        )

        if conversation is None:
            return None, []

        messages = repo.get_recent_chat_messages(
            connection,
            conversation_id=conversation_id,
            before_sequence=conversation["next_message_seq"],
            limit=20,
        )

        # 과거 답변이 참조한 문서 ID 확인
        document_ids = referenced_document_ids(messages)

        # 현재 회원의 문서 접근권한을 DB에서 확인
        allowed_ids = get_allowed_document_ids(
            connection,
            document_ids=document_ids,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=conversation["complex_id"],
            role=role,
        )

        # 권한이 회수된 문서의 과거 대화 쌍 제거
        safe_messages = filter_history_messages(
            messages,
            allowed_ids,
        )

        return conversation, safe_messages


def _guard_stream_events(on_event, *, sources, user, complex_id, access_token):
    """Recheck source access immediately before releasing the first answer token."""
    if on_event is None:
        return None
    checked = False

    async def forward(name, data):
        nonlocal checked
        if name == "delta" and not checked:
            if sources:
                await authorize_document_access(
                    user=user, complex_id=complex_id, access_token=access_token,
                )

                def verify_sources():
                    candidate = {"role": "assistant", "sources": sources}
                    ids = referenced_document_ids([candidate])
                    with connect_database() as connection:
                        allowed = get_allowed_document_ids(
                            connection, document_ids=ids, member_id=user.member_id,
                            organization_id=user.organization_id, complex_id=complex_id,
                            role=user.role,
                        )
                    return message_is_accessible(candidate, allowed)

                if not await run_in_threadpool(verify_sources):
                    raise HTTPException(403, "Answer source access changed")
            checked = True
        await on_event(name, data)

    return forward


# Agent 결과 저장용 별도 연결 생성
def _save_conversation_messages(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    message: str,
    answer: str,
    sources: list[dict],
    expected_next_message_seq: int,
    request_key: UUID,
    owner_token: UUID,
) -> tuple[dict, dict]:
    """Agent 실행 결과를 하나의 트랜잭션으로 저장한다."""

    with connect_database() as connection:
        return repo.save_message_pair(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            message=message,
            answer=answer,
            sources=sources,
            expected_next_message_seq=expected_next_message_seq,
            request_key=request_key,
            owner_token=owner_token,
        )


# 조회 -> Agent 실행 -> 저장 흐름 관리
async def send_conversation_message(
    *,
    conversation_id: UUID,
    body: MessageCreate,
    user: VerifiedUserContext,
    access_token: str,
    request_key: UUID,
    on_event=None,
) -> dict:
    """멱등성 검증 후 AI를 실행하고 결과를 저장한다."""

    # 1. 대화방 소유권과 기존 대화 조회
    conversation, previous_messages = await run_in_threadpool(
        _load_conversation_context,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        role=user.role,
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    # 2. 요청 내용의 해시 계산
    payload_hash = request_hash(
        operation="MESSAGE",
        conversation_id=conversation_id,
        complex_id=conversation["complex_id"],
        message=body.message,
        top_k=body.top_k,
    )

    # 3. DB에서 멱등성 요청 선점
    try:
        owner_token, previous_result = await _claim_request_safely(
            member_id=user.member_id,
            organization_id=user.organization_id,
            operation="MESSAGE",
            request_key=request_key,
            payload_hash=payload_hash,
            conversation_id=conversation_id,
        )

    except IdempotencyKeyReuse as exc:
        raise HTTPException(
            status_code=409,
            detail="IDEMPOTENCY_KEY_REUSE",
        ) from exc

    except IdempotencyConflict as exc:
        raise HTTPException(
            status_code=409,
            detail="Request already processing",
        ) from exc

    # 동일 요청이 이미 완료되었다면 LLM을 실행하지 않음
    if previous_result is not None:
        def sanitize_cached():
            with connect_database() as connection:
                return mask_cached_response(
                    previous_result,
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    complex_id=conversation["complex_id"],
                    role=user.role,
                )

        return await run_in_threadpool(sanitize_cached)

    if owner_token is None:
        raise HTTPException(
            status_code=503,
            detail="Invalid idempotency state",
        )

    lease_task = asyncio.create_task(_maintain_request_lease(
        member_id=user.member_id, organization_id=user.organization_id,
        operation="MESSAGE", request_key=request_key, owner_token=owner_token,
    ))
    # 요청 선점 이후에는 실행 실패를 정리
    try:
        # 4. 기존 대화 이력 구성
        raw_history = build_conversation_history(
            previous_messages
        )

        settings = get_settings()

        _, search_budget, reserved_summary = allocate_history_budget(
            settings.agent_history_token_budget, conversation['next_message_seq'] > 21,
        )
        summary_history = []
        summary_sources = []
        summarized_until = 0
        older_messages = []
        older_history = []
        before_sequence = conversation["next_message_seq"] - 20
        scope = dict(
            conversation_id=conversation_id,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=conversation["complex_id"],
            role=user.role,
            before_sequence=before_sequence,
        )
        if reserved_summary > 0:
            try:
                summary_history, summary_sources, summarized_until = await run_in_threadpool(
                    load_or_refresh_summary,
                    **scope,
                    token_budget=reserved_summary,
                    model_name=settings.openai_model,
                )
            except Exception as exc:
                logger.warning(
                    "Incremental summary unavailable: error_type=%s",
                    type(exc).__name__,
                )
        if search_budget > 0:
            try:
                older_messages = await run_in_threadpool(
                    _load_older_history,
                    **scope,
                    query=body.message,
                    after_sequence=0,
                )
                older_history = trim_history_by_tokens(
                    build_conversation_history(older_messages),
                    token_budget=search_budget,
                    model_name=settings.openai_model,
                )
            except Exception as exc:
                logger.warning(
                    "Older history unavailable: error_type=%s",
                    type(exc).__name__,
                )
                older_messages = []
                older_history = []

        summary_messages = []
        if reserved_summary > 0 and not summary_history:
            try:
                candidates = await run_in_threadpool(_load_summary_history, **scope)
                selected_sequences = {
                    item["sequence_number"]
                    for item in (older_messages[-len(older_history):] if older_history else [])
                }

                summary_messages = [
                    item for item in candidates
                    if item["sequence_number"] not in selected_sequences
                ]
                summary_history, summary_messages = build_older_summary_with_messages(
                    summary_messages,
                    token_budget=reserved_summary,
                    model_name=settings.openai_model,
                )
            except Exception as exc:
                logger.warning(
                    "Extractive summary unavailable: error_type=%s",
                    type(exc).__name__,
                )
                summary_messages = []
                summary_history = []

        recent_budget = settings.agent_history_token_budget - count_history_tokens(
            summary_history + older_history,
            model_name=settings.openai_model,
        )
        recent_history = trim_history_by_tokens(
            raw_history,
            token_budget=recent_budget,
            model_name=settings.openai_model,
        )

        history = summary_history + older_history + recent_history
        logger.info(
            "[AI HISTORY] messages=%d recent_messages=%d/%d "
            "summary_tokens=%d search_tokens=%d recent_tokens=%d "
            "estimated_tokens=%d budget=%d summarized_until=%d",
            len(history), len(recent_history), len(raw_history),
            count_history_tokens(summary_history, model_name=settings.openai_model),
            count_history_tokens(older_history, model_name=settings.openai_model),
            count_history_tokens(recent_history, model_name=settings.openai_model),
            count_history_tokens(history, model_name=settings.openai_model),
            settings.agent_history_token_budget, summarized_until,
        )

        # 5. RAG 도구 생성
        # Conservatively inherit all ACL-validated history sources when
        # generating a new answer, so later revocation remains enforceable.
        sources: list[dict] = list(summary_sources)
        for source in (
            selected_history_sources(previous_messages, recent_history)
            + selected_history_sources(older_messages, older_history)
            + [source for item in (summary_messages if summary_history else [])
               if item["role"] == "assistant" for source in item.get("sources", [])]
        ):
            if source not in sources:
                sources.append(source)

        sources = inherited_access_dependencies(sources)
        document_tools = create_document_tools(
            user=user,
            complex_id=conversation["complex_id"],
            access_token=access_token,
            top_k=body.top_k,
            sources=sources,
        )

        expected_next_message_seq = (
            conversation["next_message_seq"]
        )

        # 6. Agent 실행
        # 이 구간에서는 DB 연결을 점유하지 않는다.
        answer = await run_chat(
            body.message,
            user,
            history,
            **({"on_event": _guard_stream_events(
                on_event, sources=sources, user=user,
                complex_id=conversation["complex_id"], access_token=access_token,
            )} if on_event is not None else {}),
            extra_tools=[
                *document_tools,
                *create_inventory_tools(
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    sources=sources,
                ),
            ],
        )

        # 7. 메시지 + 멱등성 완료를 같은 트랜잭션으로 저장
        user_message, assistant_message = await run_in_threadpool(
            _save_conversation_messages,
            conversation_id=conversation_id,
            member_id=user.member_id,
            organization_id=user.organization_id,
            message=body.message,
            answer=answer,
            sources=sources,
            expected_next_message_seq=expected_next_message_seq,
            request_key=request_key,
            owner_token=owner_token,
        )

        response =  {
            "user_message": user_message,
            "assistant_message": assistant_message,
        }

        return await run_in_threadpool(
            _sanitize_response,
            response,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=conversation["complex_id"],
            role=user.role,
        )

    except (Exception, asyncio.CancelledError) as exc:
        # 실패한 실행이 소유한 미완료 요청만 정리
        try:
            with anyio.CancelScope(shield=True):
                await run_in_threadpool(
                    release_request,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    operation="MESSAGE",
                    request_key=request_key,
                    owner_token=owner_token,
                )
        except Exception as log_error:
            logger.error("Failed to release idempotency request: error_type=%s", type(log_error).__name__)

        if isinstance(exc, LookupError):
            raise HTTPException(
                status_code=404,
                detail="Conversation not found",
            ) from exc

        if isinstance(exc, ConversationConflictError):
            raise HTTPException(
                status_code=409,
                detail="Conversation changed during execution",
            ) from exc

        # 기타 예외는 기존 전역 오류 처리기로 전달
        raise
    finally:
        await _stop_lease_task(lease_task)


async def start_conversation_message(
    *,
    body: ConversationStartRequest,
    user: VerifiedUserContext,
    access_token: str,
    request_key: UUID,
    on_event=None,
) -> dict:
    """최초 메시지 실행 후 대화방과 결과를 함께 저장."""

    payload_hash = request_hash(
        operation="START",
        conversation_id=None,
        complex_id=body.complex_id,
        message=body.message,
        top_k=body.top_k,
    )

    # 1. 최초 요청 선점
    try:
        owner_token, previous_result = await _claim_request_safely(
            member_id=user.member_id,
            organization_id=user.organization_id,
            operation="START",
            request_key=request_key,
            payload_hash=payload_hash,
            conversation_id=None,
        )
    except IdempotencyKeyReuse as exc:
        raise HTTPException(
            status_code=409,
            detail="IDEMPOTENCY_KEY_REUSE",
        ) from exc
    except IdempotencyConflict as exc:
        raise HTTPException(
            status_code=409,
            detail="Request already processing",
        ) from exc

    if previous_result is not None:
        def sanitize_cached():
            with connect_database() as connection:
                return mask_cached_response(
                    previous_result,
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    complex_id=body.complex_id,
                    role=user.role,
                )

        return await run_in_threadpool(sanitize_cached)

    if owner_token is None:
        raise HTTPException(
            status_code=503,
            detail="Invalid idempotency state",
        )

    lease_task = asyncio.create_task(_maintain_request_lease(
        member_id=user.member_id, organization_id=user.organization_id,
        operation="START", request_key=request_key, owner_token=owner_token,
    ))
    try:
        # 2. 신규 대화이므로 이전 이력 없음
        sources: list[dict] = []

        document_tools = create_document_tools(
            user=user,
            complex_id=body.complex_id,
            access_token=access_token,
            top_k=body.top_k,
            sources=sources,
        )

        # 3. Agent 실행
        answer = await run_chat(
            body.message,
            user,
            [],
            **({"on_event": _guard_stream_events(
                on_event, sources=sources, user=user,
                complex_id=body.complex_id, access_token=access_token,
            )} if on_event is not None else {}),
            extra_tools=[
                *document_tools,
                *create_inventory_tools(
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    sources=sources,
                ),
            ],
        )

        # 4. 짧은 DB 트랜잭션에서 최종 저장
        def persist():
            with connect_database() as connection:
                return repo.save_started_conversation(
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    complex_id=body.complex_id,
                    message=body.message,
                    answer=answer,
                    sources=sources,
                    request_key=request_key,
                    owner_token=owner_token,
                )

        response =  await run_in_threadpool(persist)
        return await run_in_threadpool(
            _sanitize_response,
            response,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=body.complex_id,
            role=user.role,
        )

    except (Exception, asyncio.CancelledError) as exc:
        # 현재 실행이 소유한 미완료 요청만 해제
        try:
            with anyio.CancelScope(shield=True):
                await run_in_threadpool(
                    release_request,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    operation="START",
                    request_key=request_key,
                    owner_token=owner_token,
                )
        except Exception as log_error:
            logger.error("Failed to release START request: error_type=%s", type(log_error).__name__)

        if isinstance(exc, ConversationConflictError):
            raise HTTPException(
                status_code=409,
                detail="Conversation start conflict",
            ) from exc

        raise
    finally:
        await _stop_lease_task(lease_task)


def _sanitize_response(
    response: dict,
    *,
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
) -> dict:
    """응답 반환 직전 현재 문서 ACL을 다시 적용한다."""
    with connect_database() as connection:
        return mask_cached_response(
            response,
            connection,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
        )


def _load_older_history(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
    before_sequence: int,
    query: str,
    after_sequence: int = 0,
) -> list[dict]:
    terms = history_search_terms(query)
    if before_sequence <= 1 or not terms:
        return []
    with connect_database() as connection:
        messages = repo.search_older_chat_messages(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            before_sequence=before_sequence,
            terms=terms,
            after_sequence=after_sequence,
        )
        allowed = get_allowed_document_ids(
            connection,
            document_ids=referenced_document_ids(messages),
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
        )
        return filter_history_messages(messages, allowed)


def _load_summary_history(
    *, conversation_id: UUID, member_id: int, organization_id: int,
    complex_id: int | None, role: str, before_sequence: int,
) -> list[dict]:
    with connect_database() as connection:
        messages = repo.get_older_summary_messages(
            connection, conversation_id=conversation_id,
            member_id=member_id, organization_id=organization_id,
            before_sequence=before_sequence,
        )
        allowed = get_allowed_document_ids(
            connection, document_ids=referenced_document_ids(messages),
            member_id=member_id, organization_id=organization_id,
            complex_id=complex_id, role=role,
        )
        return filter_history_messages(messages, allowed)
