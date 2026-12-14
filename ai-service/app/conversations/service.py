"""대화 이력 조회, 접근 권한 및 멱등성 검증, Agent 실행과 메시지 저장을 관리"""

import asyncio
import logging
import anyio
from uuid import UUID

# 최종 답변에 사용된느 Source 목록을 별도로 복사하기 위해 사용
# Tool에서 관리하던 원본 Source 목록이 변경되더라도 확정된 권한 의존성에 영향을 주지 않도록 하는 목적
from copy import deepcopy
from fastapi import HTTPException
from starlette.concurrency import run_in_threadpool

from app.agent.service import run_chat
from app.agent.tools.asset_tools import create_asset_tools
from app.agent.tools.workorder_tools import create_workorder_tools
from app.agent.tools.booking_tools import create_booking_tools
from app.agent.tools.document_tools import create_document_tools
from app.agent.tools.inventory_tools import create_inventory_tools

from app.api.dependencies.authorization import (
    authorize_household_chat,
    authorize_admin_permission,
    authorize_document_access,
)

from app.conversations.access import (
    await_access_checks,
    INVENTORY_READ,
    ASSET_READ,
    filter_history_messages,
    inherited_access_dependencies,
    effective_document_role,
    require_document_sources,
    require_document_acl,
    require_inventory_sources,
    effective_inventory_access,
    effective_cached_inventory_access,
    effective_asset_access,
    effective_cached_asset_access,
    require_asset_sources,
    get_allowed_document_ids,
    mask_cached_response,
    message_is_accessible,
    referenced_document_ids,
    filter_workorder_history,
    require_workorder_sources,
    has_workorder_dependency,
    resolve_workorder_access,
    workorder_sources_accessible,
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


def _log_saved_acl(assistant_message: dict, expected_sources: list[dict]) -> None:
    """저장된 출처의 정합성만 기록한다. 답변, 문서 내용 및 인증 정보는 기록하지 않는다."""
    stored_sources = assistant_message.get("sources")
    ids = referenced_document_ids([{
        "role": "assistant",
        "sources": stored_sources,
    }])
    logger.info(
        "[AI ACL] saved message=%s sequence=%s sources=%d documents=%d "
        "capabilities=%d workorder=%s matches_expected=%s",
        assistant_message.get("id"),
        assistant_message.get("sequence_number"),
        len(stored_sources) if isinstance(stored_sources, list) else -1,
        sum(i > 0 for i in ids),
        sum(i < 0 for i in ids),
        has_workorder_dependency(stored_sources),
        stored_sources == expected_sources,
    )


async def _claim_request_safely(**kwargs):
    """멱등성 요청을 선점하고 실행 취소 시 선점된 요청을 안전하게 해제"""

    # 동기 DB 작업을 Thread Pool에서 실행
    claim_task = asyncio.create_task(
        run_in_threadpool(claim_request, **kwargs)
    )

    try:
        # 호출한 Coroutine이 취소되더라도 요청 선점 작업은 유지
        return await asyncio.shield(claim_task)

    except asyncio.CancelledError:
        # 실행 취소 이후에도 요청 선점 해제 작업을 수행
        with anyio.CancelScope(shield=True):

            try:
                owner_token, _ = await asyncio.shield(claim_task)

                # 요청 선점에 성공한 경우 해당 실행이 소유한 요청만 해제
                if owner_token is not None:
                    await run_in_threadpool(
                        release_request,
                        member_id=kwargs["member_id"],
                        organization_id=kwargs["organization_id"],
                        occupancy_version=kwargs.get("occupancy_version", 0),
                        operation=kwargs["operation"],
                        request_key=kwargs["request_key"],
                        owner_token=owner_token,
                    )

            except Exception as log_error:
                logger.error(
                    "Failed to clean up cancelled idempotency claim: error_type=%s",
                    type(log_error).__name__
                )
        raise


async def _recheck_chat_permission(user, complex_id, access_token):
    """사용자의 계정 유형 및 Role에 따른 현재 AI 채팅 접근 권한을 재검증"""

    if user.account_type == "HOUSEHOLD":
        await authorize_household_chat(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )

    elif user.role == "ADMIN":
        await authorize_admin_permission(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
            permission_code="AI_CHAT",
        )

    elif user.role == "TECHNICIAN":
        await authorize_document_access(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )

    elif user.role != "USER":
        raise HTTPException(
            status_code=403,
            detail="Chat access denied",
        )


async def _maintain_request_lease(**identity) -> None:
    """DB 연결을 지속적으로 점유하지 않고 처리 중인 멱등성 요청의 Lease를 갱신"""

    while True:
        # 60초 간격으로 Lease 갱신
        await asyncio.sleep(60)

        try:
            # 요청 소유권을 잃은 경우 Lease 갱신 종료
            if not await run_in_threadpool(renew_request, **identity):
                return

        except Exception as log_error:
            logger.error(
                "Failed to renew idempotency lease: error_type=%s",
                type(log_error).__name__
            )

            # 다음 주기에 다시 갱신을 시도하며 최종 저장 시에도 요청 소유권을 검증


async def _stop_lease_task(task: asyncio.Task) -> None:
    """Lease 갱신 Task를 취소하고 종료가 완료될 때까지 대기"""
    task.cancel()

    # 외부 실행 취소의 영향을 받지 않도록 Task 종료 처리
    with anyio.CancelScope(shield=True):
        await asyncio.gather(task, return_exceptions=True)


# 대화 소유권과 최근 메시지를 한 연결로 조회
def _load_conversation_context(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    role: str,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
    pending_workorder: bool = False,
) -> tuple[dict | None, list[dict]]:
    """대화방의 소유권을 확인하고 현재 ACL을 적용한 최근 대화 이력을 반환"""

    with connect_database() as connection:

        # 사용자 및 조직 범위에 해당하는 대화방 조회
        conversation = repo.get_conversation(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            **({"occupancy_version": occupancy_version} if occupancy_version else {}),
        )

        if conversation is None:
            return None, []

        # 최근 메시지 최대 20개 조회
        messages = repo.get_recent_chat_messages(
            connection,
            conversation_id=conversation_id,
            before_sequence=conversation["next_message_seq"],
            limit=20,
        )

        # 이전 대화가 참조한 문서 및 접근 권한 의존성 ID 추출
        document_ids = referenced_document_ids(messages)

        # 현재 사용자의 문서 접근 가능 범위 조회
        allowed_ids = get_allowed_document_ids(
            connection,
            document_ids=document_ids,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=conversation["complex_id"],
            role=role,
            inventory_allowed=inventory_allowed, asset_allowed=asset_allowed,
        )

        # 현재 접근 권한을 충족하지 않는 대화 쌍 제외
        safe_messages = filter_history_messages(
            messages,
            allowed_ids,
            pending_workorder=pending_workorder,
        )

        return conversation, safe_messages


def _guard_stream_events(
    on_event,
    *,
    sources,
    user,
    complex_id,
    access_token,
    on_document_sources=None,
):
    """최종 답변 생성 단계의 Source를 확정하고 접근 권한을 검증"""

    if on_event is None:
        return None

    # 최종 답변 생성 시점에 확정된 접근 권한 의존성
    confirmed_sources = None

    async def forward(name, data):
        nonlocal confirmed_sources

        # 최종 답변 생성 단계에 진입하는 경우
        if name == "final_ready":

            # 기존 직원 계정의 조회 범위에서만 실시간 답변 전달 허용
            if (
                user.account_type != "PERSONAL"
                or user.role not in ("ADMIN", "TECHNICIAN")
                or on_document_sources is None
                or has_workorder_dependency(sources)
            ):
                return

            # 최종 답변 생성 이후 Source 변경 방지
            snapshot = deepcopy(sources)

            # 현재 AI 채팅 접근 권한 검증
            await _recheck_chat_permission(
                user,
                complex_id,
                access_token,
            )

            if snapshot:

                # 실제 Source에 필요한 권한만 확인하고 독립적인 검증은 동시에 실행
                await await_access_checks(
                    require_document_sources(user, complex_id, access_token, snapshot),
                    require_inventory_sources(user, complex_id, access_token, snapshot),
                    require_asset_sources(user, complex_id, access_token, snapshot),
                )

                def verify_sources():
                    """현재 ACL을 기준으로 Source 접근 가능 여부 검증"""

                    candidate = {
                        "role": "assistant",
                        "sources": snapshot,
                    }

                    ids = referenced_document_ids([candidate])

                    # 위의 권한 검증이 모두 성공한 경우에만 업무별 접근권한 적용
                    scope = dict(
                        document_ids=ids,
                        member_id=user.member_id,
                        organization_id=user.organization_id,
                        complex_id=complex_id,
                        role=user.role,
                        inventory_allowed=INVENTORY_READ in ids,
                        asset_allowed=ASSET_READ in ids,
                    )

                    if any(i > 0 for i in ids):
                        with connect_database() as connection:
                            allowed = get_allowed_document_ids(connection, **scope)
                    else:
                        allowed = get_allowed_document_ids(None, **scope)

                    return message_is_accessible(candidate, allowed)

                if not await run_in_threadpool(verify_sources):
                    raise HTTPException(
                        status_code=403,
                        detail="Answer source access changed",
                    )

            if sources != snapshot:
                raise HTTPException(
                    status_code=403,
                    detail="Answer sources changed",
                )

            confirmed_sources = snapshot

            # API 계층에서 Chunk별 권한을 재검증할 수 있도록 전달
            on_document_sources(
                deepcopy(confirmed_sources)
            )

            await on_event("final_ready", {})
            return

        if name == "delta":

            # 최종 답변 생성 이전의 원본 Token은 전달하지 않음
            if confirmed_sources is None:
                return

            # 확정된 Source가 변경되었는지 검증
            if sources != confirmed_sources:
                raise HTTPException(
                    status_code=403,
                    detail="Answer sources changed",
                )

            # API 계층의 권한 재검증 대상 Token으로 전달
            await on_event("verified_delta", data)
            return

        # 업무 조회 및 답변 생성 상태 전달
        if name == "status":
            await on_event(name, data)

    return forward


# Agent 결과 저장용 별도 연결 생성
def _save_conversation_messages(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    message: str,
    answer: str,
    sources: list[dict],
    expected_next_message_seq: int,
    request_key: UUID,
    owner_token: UUID,
) -> tuple[dict, dict]:
    """사용자 메시지, Agent 답변 및 멱등성 처리 결과를 하나의 Transaction에서 저장"""

    with connect_database() as connection:
        return repo.save_message_pair(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            **({"occupancy_version": occupancy_version} if occupancy_version else {}),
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
    on_document_sources=None,
) -> dict:
    """기존 대화의 접근 권한과 멱등성을 검증하고 Agent 실행 결과를 저장 및 반환"""

    # 1. 대화방 소유권 확인 및 ACL이 적용된 대화 이력 조회
    conversation, previous_messages = await run_in_threadpool(
        _load_conversation_context,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
        role=user.role,
    )

    if conversation is None:
        raise HTTPException(
            status_code=404,
            detail="Conversation not found",
        )

    # 현재 AI 채팅 접근 권한 재검증
    await _recheck_chat_permission(
        user,
        conversation["complex_id"],
        access_token,
    )

    # 문서 및 업무별 접근 권한 조회
    document_role = await effective_document_role(
        user,
        conversation["complex_id"],
        access_token,
    )

    inventory_allowed = await effective_inventory_access(
        user,
        conversation["complex_id"],
        access_token,
    )

    asset_allowed = await effective_asset_access(
        user,
        conversation["complex_id"],
        access_token,
    )

    # 현재 접근 권한을 적용하여 대화방 및 최근 대화 이력 재조회
    checked_conversation, previous_messages = await run_in_threadpool(
        _load_conversation_context,
        conversation_id=conversation_id,
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
        role=document_role,
        inventory_allowed=inventory_allowed,
        asset_allowed=asset_allowed,
        pending_workorder=True,
    )

    # 권한 검증 과정에서 대화방의 접근 범위가 변경되었는지 확인
    if (
        checked_conversation is None
        or checked_conversation["complex_id"] != conversation["complex_id"]
    ):
        raise HTTPException(
            status_code=409,
            detail="Conversation scope changed",
        )

    conversation = checked_conversation

    # DB Connection 반환 이후 WorkOrder 접근 권한 검증
    previous_messages = await filter_workorder_history(
        previous_messages,
        user=user,
        complex_id=conversation["complex_id"],
        access_token=access_token,
    )

    # 2. 멱등성 검증에 사용할 요청 Payload Hash 생성
    payload_hash = request_hash(
        operation="MESSAGE",
        conversation_id=conversation_id,
        complex_id=conversation["complex_id"],
        message=body.message,
        top_k=body.top_k,
    )

    # 3. 동일 요청의 중복 실행을 방지하기 위한 요청 선점
    try:
        owner_token, previous_result = await _claim_request_safely(
            member_id=user.member_id,
            organization_id=user.organization_id,
            **user.occupancy_scope(),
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

    # 이미 완료된 요청은 Agent를 실행하지 않고 저장된 결과 재사용
    if previous_result is not None:
        cached_role = await effective_document_role(user, conversation["complex_id"], access_token)
        cached_inventory = await effective_cached_inventory_access(user, conversation["complex_id"], access_token, previous_result)
        cached_asset = await effective_cached_asset_access(user, conversation["complex_id"], access_token, previous_result)
        cached_sources = previous_result.get("assistant_message", {}).get("sources", [])
        cached_workorder = await resolve_workorder_access(user, conversation["complex_id"], access_token, cached_sources)
        def sanitize_cached():
            """저장된 멱등성 응답에 현재 ACL을 적용하여 반환"""
            with connect_database() as connection:
                return mask_cached_response(
                    previous_result,
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    complex_id=conversation["complex_id"],
                    role=cached_role,
                    inventory_allowed=cached_inventory, asset_allowed=cached_asset,
                    workorder_access=cached_workorder,
                )

        result = await run_in_threadpool(sanitize_cached)
        if cached_asset and not await effective_asset_access(user, conversation["complex_id"], access_token):
            cached_asset = False
            result = await run_in_threadpool(sanitize_cached)
        if cached_inventory and not await effective_inventory_access(user, conversation["complex_id"], access_token):
            cached_inventory = False
            result = await run_in_threadpool(sanitize_cached)
        if cached_role == "ADMIN":
            await require_document_sources(user, conversation["complex_id"], access_token, previous_result.get("assistant_message", {}).get("sources", []))
        await _recheck_chat_permission(user, conversation["complex_id"], access_token)
        if has_workorder_dependency(cached_sources):
            cached_workorder = await resolve_workorder_access(user, conversation["complex_id"], access_token, cached_sources)
            result = await run_in_threadpool(sanitize_cached)
        if on_document_sources is not None:
            on_document_sources(cached_sources)
        return result

    if owner_token is None:
        raise HTTPException(
            status_code=503,
            detail="Invalid idempotency state",
        )

    # Agent 실행 중 멱등성 요청의 Lease를 유지하는 Task 생성
    lease_task = asyncio.create_task(_maintain_request_lease(
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
        operation="MESSAGE",
        request_key=request_key,
        owner_token=owner_token,
    ))

    # 요청 선점 이후에는 실행 실패를 정리
    try:
        # 4. 기존 DB 메시지를 Agent 대화 이력으로 변환
        raw_history = build_conversation_history(previous_messages)

        settings = get_settings()

        # 최근 대화, 과거 대화 검색 및 요약을 위한 Token Budget 분배
        _, search_budget, reserved_summary = allocate_history_budget(
            settings.agent_history_token_budget,
            conversation['next_message_seq'] > 21,
        )

        summary_history = []
        summary_sources = []
        summarized_until = 0
        older_messages = []
        older_history = []
        before_sequence = conversation["next_message_seq"] - 20

        # 과거 대화 조회 및 ACL 검증에 사용할 접근 범위 구성
        scope = dict(
            conversation_id=conversation_id,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=conversation["complex_id"],
            **user.occupancy_scope(),
            role=document_role,
            before_sequence=before_sequence,
            inventory_allowed=inventory_allowed,
            asset_allowed=asset_allowed,
        )

        async def summary_workorder_check(sources):
            """증분 요약에 포함된 업무별 접근 권한을 현재 권한으로 재검증"""

            try:
                await _recheck_chat_permission(
                    user,
                    conversation["complex_id"],
                    access_token,
                )

                await require_document_sources(
                    user,
                    conversation["complex_id"],
                    access_token,
                    sources,
                )

                await require_inventory_sources(
                    user,
                    conversation["complex_id"],
                    access_token,
                    sources,
                )

                await require_asset_sources(
                    user,
                    conversation["complex_id"],
                    access_token,
                    sources,
                )

            except HTTPException as exc:
                if exc.status_code == 403:
                    return False

                raise

            decision = await resolve_workorder_access(
                user,
                conversation["complex_id"],
                access_token,
                sources,
            )

            return workorder_sources_accessible(
                sources,
                decision,
            )

        def check_summary_from_worker(sources):
            """Thread Pool에서 비동기 접근 권한 검증을 실행"""

            return anyio.from_thread.run(
                summary_workorder_check,
                sources,
            )

        # 저장된 증분 요약 조회 또는 갱신
        if reserved_summary > 0:
            try:
                summary_history, summary_sources, summarized_until = await run_in_threadpool(
                    load_or_refresh_summary,
                    **scope,
                    token_budget=reserved_summary,
                    model_name=settings.openai_model,
                    workorder_check=check_summary_from_worker,
                )

            except Exception as exc:
                logger.warning(
                    "Incremental summary unavailable: error_type=%s",
                    type(exc).__name__,
                )

        # 현재 질문과 관련된 과거 대화 검색
        if search_budget > 0:
            try:
                older_messages = await run_in_threadpool(
                    _load_older_history,
                    **scope,
                    query=body.message,
                    after_sequence=0,
                    pending_workorder=True,
                )

                # 과거 대화에 포함된 WorkOrder 접근 권한 검증
                older_messages = await filter_workorder_history(
                    older_messages,
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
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

        # 증분 요약을 사용할 수 없는 경우 발췌 요약으로 대체
        if reserved_summary > 0 and not summary_history:
            try:
                candidates = await run_in_threadpool(
                    _load_summary_history,
                    **scope,
                    pending_workorder=True,
                )

                # 발췌 요약 대상 대화의 WorkOrder 접근 권한 검증
                candidates = await filter_workorder_history(
                    candidates,
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                )

                # 검색 이력과 요약 대상 메시지의 중복 방지를 위한 Sequence 수집
                selected_sequences = {
                    item["sequence_number"]
                    for item in (older_messages[-len(older_history):] if older_history else [])
                }

                summary_messages = [
                    item
                    for item in candidates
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

        # 요약 및 검색 이력을 제외한 최근 대화의 Token Budget 계산
        recent_budget = settings.agent_history_token_budget - count_history_tokens(
            summary_history + older_history,
            model_name=settings.openai_model,
        )

        recent_history = trim_history_by_tokens(
            raw_history,
            token_budget=recent_budget,
            model_name=settings.openai_model,
        )

        # 요약, 과거 검색 이력 및 최근 대화를 통합
        history = summary_history + older_history + recent_history
        logger.info(
            "[AI HISTORY] messages=%d recent_messages=%d/%d "
            "summary_tokens=%d search_tokens=%d recent_tokens=%d "
            "estimated_tokens=%d budget=%d summarized_until=%d",

            len(history),
            len(recent_history),
            len(raw_history),

            count_history_tokens(summary_history, model_name=settings.openai_model),
            count_history_tokens(older_history, model_name=settings.openai_model),
            count_history_tokens(recent_history, model_name=settings.openai_model),
            count_history_tokens(history, model_name=settings.openai_model),

            settings.agent_history_token_budget, summarized_until,
        )

        # 5. 이전 대화의 Source 상속 및 Agent Tool 구성
        # ACL 검증이 완료된 대화 이력의 접근 권한 의존성을 상속하여
        # 이후 접근 권한이 회수되는 경우에도 재검증할 수 있도록 유지
        # 실제 Agent에 전달하는 요약이 존재할 때만 요약의 ACL을 상속한다.
        sources: list[dict] = list(summary_sources) if summary_history else []
        for source in (
            selected_history_sources(previous_messages, recent_history)
            + selected_history_sources(older_messages, older_history)
            + [
                source
                for item in (
                    summary_messages
                    if summary_history
                    else []
                )
                if item["role"] == "assistant"
                for source in item.get("sources", [])
            ]
        ):
            if source not in sources:
                sources.append(source)

        # 이전 대화 및 요약의 Source를 내부 접근 권한 의존성으로 변환
        sources = inherited_access_dependencies(sources)

        # 사용자 접근 범위에 해당하는 RAG 문서 Tool 생성
        document_tools = create_document_tools(
            user=user,
            complex_id=conversation["complex_id"],
            access_token=access_token,
            top_k=body.top_k,
            sources=sources,
        )

        # 동시 메시지 저장 충돌을 검증하기 위한 다음 Sequence 보관
        expected_next_message_seq = (
            conversation["next_message_seq"]
        )

        # Agent 실행 전 상속된 Source 및 현재 AI 채팅 접근 권한 재검증
        await _recheck_chat_permission(
            user,
            conversation["complex_id"],
            access_token,
        )

        await require_document_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_inventory_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_asset_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_workorder_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        # Agent에 이전 대화 이력을 전달하기 전 문서 ACL 재검증
        await require_document_acl(
            user,
            conversation["complex_id"],
            sources,
        )

        # 6. Agent 실행
        # LLM 및 외부 Tool 호출 중에는 DB 연결을 점유하지 않음
        answer = await run_chat(
            body.message,
            user,
            history,
            # 현재 Source는 이전 대화의 의존성뿐이다. Agent가 이력을 사용하지
            # 않는 경로를 선택한 경우에만 Tool 실행 전에 같은 리스트를 비운다.
            **({"on_history_discarded": sources.clear} if sources else {}),
            **(
                {"on_event": _guard_stream_events(
                    on_event,
                    sources=sources,
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    on_document_sources=on_document_sources,
                )}
                if on_event is not None
                else {}
            ),
            tools=[
                # RAG 문서 검색 및 조회 Tool
                *document_tools,

                # Inventory 부품 및 재고 조회 Tool
                *create_inventory_tools(
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    sources=sources,
                ),

                # Asset 설비 검색 및 상세 정보 조회 Tool
                *create_asset_tools(
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    sources=sources,
                ),
                *create_workorder_tools(
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    sources=sources,
                ),
                *create_booking_tools(
                    user=user,
                    complex_id=conversation["complex_id"],
                    access_token=access_token,
                    sources=sources,
                ),
            ],
        )

        # Agent 실행 과정에서 접근 권한이 변경되었는지 재검증
        await _recheck_chat_permission(
            user,
            conversation["complex_id"],
            access_token,
        )

        await require_document_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_inventory_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_asset_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_workorder_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        # Agent 실행 이후 참조한 문서의 현재 ACL 재검증
        await require_document_acl(
            user,
            conversation["complex_id"],
            sources,
        )

        # 7. 메시지 저장 및 멱등성 완료 처리를 하나의 Transaction에서 수행
        user_message, assistant_message = await run_in_threadpool(
            _save_conversation_messages,
            conversation_id=conversation_id,
            member_id=user.member_id,
            organization_id=user.organization_id,
            **user.occupancy_scope(),
            message=body.message,
            answer=answer,
            sources=sources,
            expected_next_message_seq=expected_next_message_seq,
            request_key=request_key,
            owner_token=owner_token,
        )

        _log_saved_acl(assistant_message, sources)

        # 사용자 메시지 및 Agent 답변으로 응답 구성
        response = {
            "user_message": user_message,
            "assistant_message": assistant_message,
        }

        # 최종 응답 반환 직전 현재 접근 권한 재검증
        await _recheck_chat_permission(
            user,
            conversation["complex_id"],
            access_token,
        )

        await require_document_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_inventory_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        await require_asset_sources(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        # 현재 문서 및 업무별 접근 권한 조회
        document_role = await effective_document_role(
            user,
            conversation["complex_id"],
            access_token,
        )

        inventory_allowed = await effective_inventory_access(
            user,
            conversation["complex_id"],
            access_token,
        )

        asset_allowed = await effective_asset_access(
            user,
            conversation["complex_id"],
            access_token,
        )

        decision = await resolve_workorder_access(
            user,
            conversation["complex_id"],
            access_token,
            sources,
        )

        if not workorder_sources_accessible(sources, decision):
            raise HTTPException(403, "WorkOrder access denied")

        # 최종 응답에 현재 ACL 적용
        result = await run_in_threadpool(
            _sanitize_response,
            response,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=conversation["complex_id"],
            role=document_role,
            inventory_allowed=inventory_allowed,
            asset_allowed=asset_allowed,
            workorder_access=decision,
        )

        # SSE 응답 반환 시 사용할 내부 접근 권한 의존성 전달
        if on_document_sources is not None:
            on_document_sources(sources)

        return result

    # Agent 실행 실패 또는 취소에 따른 요청 정리
    except (Exception, asyncio.CancelledError) as exc:
        # 실패한 실행이 소유한 미완료 요청만 정리
        try:
            with anyio.CancelScope(shield=True):

                # 현재 실행이 소유한 미완료 멱등성 요청만 해제
                await run_in_threadpool(
                    release_request,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    **user.occupancy_scope(),
                    operation="MESSAGE",
                    request_key=request_key,
                    owner_token=owner_token,
                )

        except Exception as log_error:
            logger.error(
                "Failed to release idempotency request: error_type=%s",
                type(log_error).__name__
            )

        # 실행 중 대화방이 삭제된 경우 처리
        if isinstance(exc, LookupError):
            raise HTTPException(
                status_code=404,
                detail="Conversation not found",
            ) from exc

        # 실행 중 대화 상태가 변경된 경우 충돌 처리
        if isinstance(exc, ConversationConflictError):
            raise HTTPException(
                status_code=409,
                detail="Conversation changed during execution",
            ) from exc

        # 기타 예외는 기존 전역 오류 처리기로 전달
        raise

    # 요청 처리 완료 여부와 관계없이 Lease 갱신 Task 종료
    finally:
        await _stop_lease_task(lease_task)


async def start_conversation_message(
    *,
    body: ConversationStartRequest,
    user: VerifiedUserContext,
    access_token: str,
    request_key: UUID,
    on_event=None,
    on_document_sources=None,
) -> dict:
    """최초 메시지에 대한 멱등성을 검증하고 Agent 실행 후 신규 대화방과 메시지를 저장"""

    # 신규 대화 생성 요청의 Payload Hash 계산
    payload_hash = request_hash(
        operation="START",
        conversation_id=None,
        complex_id=body.complex_id,
        message=body.message,
        top_k=body.top_k,
    )

    # 현재 AI 채팅 접근 권한 검증
    await _recheck_chat_permission(
        user,
        body.complex_id,
        access_token,
    )

    try:
        # 1. 신규 대화의 중복 생성을 방지하기 위한 요청 선점
        owner_token, previous_result = await _claim_request_safely(
            member_id=user.member_id,
            organization_id=user.organization_id,
            **user.occupancy_scope(),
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

    # 이미 완료된 신규 대화 생성 요청의 결과 재사용
    if previous_result is not None:
        # 저장된 응답에 포함된 문서 및 업무별 현재 접근 권한 조회
        cached_role = await effective_document_role(
            user,
            body.complex_id,
            access_token,
        )

        cached_inventory = await effective_cached_inventory_access(
            user,
            body.complex_id,
            access_token,
            previous_result,
        )

        cached_asset = await effective_cached_asset_access(
            user,
            body.complex_id,
            access_token,
            previous_result,
        )

        cached_sources = previous_result.get(
            "assistant_message", {}
        ).get("sources", [])

        cached_workorder = await resolve_workorder_access(
            user,
            body.complex_id,
            access_token,
            cached_sources,
        )

        def sanitize_cached():
            """기존에 저장된 신규 대화 응답에 현재 ACL을 적용하여 반환"""
            with connect_database() as connection:
                return mask_cached_response(
                    previous_result,
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    complex_id=body.complex_id,
                    role=cached_role,
                    inventory_allowed=cached_inventory, asset_allowed=cached_asset,
                    workorder_access=cached_workorder,
                )

        result = await run_in_threadpool(sanitize_cached)
        if cached_asset and not await effective_asset_access(user, body.complex_id, access_token):
            cached_asset = False
            result = await run_in_threadpool(sanitize_cached)
        if cached_inventory and not await effective_inventory_access(user, body.complex_id, access_token):
            cached_inventory = False
            result = await run_in_threadpool(sanitize_cached)
        if cached_role == "ADMIN":
            await require_document_sources(user, body.complex_id, access_token, previous_result.get("assistant_message", {}).get("sources", []))
        await _recheck_chat_permission(user, body.complex_id, access_token)
        if has_workorder_dependency(cached_sources):
            cached_workorder = await resolve_workorder_access(user, body.complex_id, access_token, cached_sources)
            result = await run_in_threadpool(sanitize_cached)
        if on_document_sources is not None:
            on_document_sources(cached_sources)
        return result

    if owner_token is None:
        raise HTTPException(
            status_code=503,
            detail="Invalid idempotency state",
        )

    # 신규 대화 생성 요청의 Lease 갱신 Task 생성
    lease_task = asyncio.create_task(_maintain_request_lease(
        member_id=user.member_id,
        organization_id=user.organization_id,
        **user.occupancy_scope(),
        operation="START",
        request_key=request_key,
        owner_token=owner_token,
    ))

    try:
        # 2. 신규 대화이므로 빈 Source 목록으로 초기화
        sources: list[dict] = []

        # 현재 사용자 및 단지 범위에 해당하는 RAG Tool 생성
        document_tools = create_document_tools(
            user=user,
            complex_id=body.complex_id,
            access_token=access_token,
            top_k=body.top_k,
            sources=sources,
        )

        # 3. 이전 대화 이력 없이 Agent 실행
        answer = await run_chat(
            body.message,
            user,
            [],
            **(
                {"on_event": _guard_stream_events(
                    on_event,
                    sources=sources,
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    on_document_sources=on_document_sources,
                )}
                if on_event is not None
                else {}
            ),
            tools=[
                *document_tools,
                *create_inventory_tools(
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    sources=sources,
                ),
                *create_asset_tools(
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    sources=sources,
                ),
                *create_workorder_tools(
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    sources=sources,
                ),
                *create_booking_tools(
                    user=user,
                    complex_id=body.complex_id,
                    access_token=access_token,
                    sources=sources,
                ),
            ],
        )

        # Agent 실행 과정에서 접근 권한이 변경되었는지 재검증
        await _recheck_chat_permission(
            user,
            body.complex_id,
            access_token,
        )

        await require_document_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        await require_inventory_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        await require_asset_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        await require_workorder_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        # 신규 대화에서 참조한 문서의 현재 ACL 재검증
        await require_document_acl(
            user,
            body.complex_id,
            sources,
        )

        # 4. 신규 대화방, 메시지 및 멱등성 처리 결과 저장
        def persist():
            """신규 대화방과 메시지 및 멱등성 처리 결과를 하나의 Transaction에서 저장"""
            with connect_database() as connection:
                return repo.save_started_conversation(
                    connection,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    **user.occupancy_scope(),
                    complex_id=body.complex_id,
                    message=body.message,
                    answer=answer,
                    sources=sources,
                    request_key=request_key,
                    owner_token=owner_token,
                )

        response = await run_in_threadpool(persist)
        _log_saved_acl(response.get("assistant_message", {}), sources)

        # 최종 응답 반환 직전 현재 접근 권한 재검증
        await _recheck_chat_permission(
            user,
            body.complex_id,
            access_token,
        )

        await require_document_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        await require_inventory_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        await require_asset_sources(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        # 현재 문서 및 업무별 접근 권한 조회
        document_role = await effective_document_role(
            user,
            body.complex_id,
            access_token,
        )

        inventory_allowed = await effective_inventory_access(
            user,
            body.complex_id,
            access_token,
        )

        asset_allowed = await effective_asset_access(
            user,
            body.complex_id,
            access_token,
        )

        decision = await resolve_workorder_access(
            user,
            body.complex_id,
            access_token,
            sources,
        )

        if not workorder_sources_accessible(sources, decision):
            raise HTTPException(403, "WorkOrder access denied")

        # 최종 응답에 현재 ACL 적용
        result = await run_in_threadpool(
            _sanitize_response,
            response,
            member_id=user.member_id,
            organization_id=user.organization_id,
            complex_id=body.complex_id,
            role=document_role,
            inventory_allowed=inventory_allowed,
            asset_allowed=asset_allowed,
            workorder_access=decision,
        )

        # SSE 응답 반환 시 사용할 내부 접근 권한 의존성 전달
        if on_document_sources is not None:
            on_document_sources(sources)

        return result

    except (Exception, asyncio.CancelledError) as exc:
        # 현재 실행이 소유한 미완료 요청만 해제
        try:
            with anyio.CancelScope(shield=True):
                await run_in_threadpool(
                    release_request,
                    member_id=user.member_id,
                    organization_id=user.organization_id,
                    **user.occupancy_scope(),
                    operation="START",
                    request_key=request_key,
                    owner_token=owner_token,
                )

        except Exception as log_error:
            logger.error(
                "Failed to release START request: error_type=%s",
                type(log_error).__name__
            )

        if isinstance(exc, ConversationConflictError):
            raise HTTPException(
                status_code=409,
                detail="Conversation start conflict",
            ) from exc

        raise

    # Lease 갱신 Task 종료 및 자원 정리
    finally:
        await _stop_lease_task(lease_task)


def _sanitize_response(
    response: dict,
    *,
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
    workorder_access=None,
) -> dict:
    """최종 응답에 현재 ACL을 적용하고 접근할 수 없는 Source 관련 응답을 마스킹"""
    with connect_database() as connection:
        return mask_cached_response(
            response,
            connection,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            inventory_allowed=inventory_allowed, asset_allowed=asset_allowed,
            workorder_access=workorder_access,
        )


def _load_older_history(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
    role: str,
    before_sequence: int,
    query: str,
    after_sequence: int = 0,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
    pending_workorder: bool = False,
) -> list[dict]:
    """현재 질문과 관련된 과거 대화 이력을 검색하고 ACL을 적용하여 반환"""

    # 과거 대화 검색에 사용할 Keyword 추출
    terms = history_search_terms(query)
    if before_sequence <= 1 or not terms:
        return []

    with connect_database() as connection:

        # 지정된 Sequence 범위에서 Keyword와 관련된 대화 검색
        messages = repo.search_older_chat_messages(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            **({"occupancy_version": occupancy_version} if occupancy_version else {}),
            before_sequence=before_sequence,
            terms=terms,
            after_sequence=after_sequence,
        )

        # 검색된 대화가 참조한 문서의 현재 접근 권한 조회
        allowed = get_allowed_document_ids(
            connection,
            document_ids=referenced_document_ids(messages),
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            inventory_allowed=inventory_allowed, asset_allowed=asset_allowed,
        )


        # 현재 ACL을 충족하는 대화 이력만 반환
        return filter_history_messages(
            messages,
            allowed,
            pending_workorder=pending_workorder,
        )


def _load_summary_history(
    *,
    conversation_id: UUID,
    member_id: int,
    organization_id: int,
    occupancy_version: int = 0,
    complex_id: int | None,
    role: str,
    before_sequence: int,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
    pending_workorder: bool = False,
) -> list[dict]:
    """발췌 요약에 사용할 과거 대화 이력을 조회하고 현재 ACL을 적용하여 반환"""

    with connect_database() as connection:

        # 지정된 Sequence 이전의 요약 대상 메시지 조회
        messages = repo.get_older_summary_messages(
            connection,
            conversation_id=conversation_id,
            member_id=member_id,
            organization_id=organization_id,
            **({"occupancy_version": occupancy_version} if occupancy_version else {}),
            before_sequence=before_sequence,
        )

        # 요약 대상 메시지가 참조한 문서 및 업무별 현재 접근 권한 조회
        allowed = get_allowed_document_ids(
            connection,
            document_ids=referenced_document_ids(messages),
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            inventory_allowed=inventory_allowed,
            asset_allowed=asset_allowed,
        )

        # 접근 권한을 충족하는 메시지만 요약 대상으로 반환
        return filter_history_messages(
            messages,
            allowed,
            pending_workorder=pending_workorder,
        )
