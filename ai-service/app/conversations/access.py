"""대화 이력에 포함된 RAG 문서 및 MCP 업무 데이터의 현재 접근권한 검증"""

import asyncio
import logging
from dataclasses import dataclass

import psycopg
from fastapi import HTTPException
from pydantic import ValidationError
from starlette.concurrency import run_in_threadpool

from app.api.dependencies.authorization import (
    authorize_asset_read,
    authorize_document_management,
    authorize_inventory_read,
    authorize_workorder_admin_read,
    authorize_workorder_my_read,
)
from app.db.connection import connect_database
from app.integrations.booking_authorization import authorize_booking_availability
from app.integrations.workorder_authorization import (
    MAX_BATCH,
    MAX_ID,
    authorize_workorder_items,
)
from app.schemas.mcp_source import McpSource

logger = logging.getLogger(__name__)

# 실제 문서 ID와 구분되는 내부 접근 권한 식별자
_DOCUMENT_LISTING_ADMIN = -1
_MCP_STAFF = -2
_DOCUMENT_LISTING_STAFF = -3
INVENTORY_READ = -4
ASSET_READ = -5

# MCP 업무별 접근 권한 식별자
_BUSINESS_MARKERS = {
    "inventory_read": INVENTORY_READ,
    "asset_read": ASSET_READ,
}

# MCP Source의 원본 Service별 접근 권한 식별자
_MCP_SERVICE_MARKERS = {
    "inventory": INVENTORY_READ,
    "asset": ASSET_READ,
}

# WorkOrder 및 Booking의 내부 접근 권한 의존성 유형
_WORKORDER_KINDS = (
    "workorder_read",
    "workorder_item_read",
    "workorder_my_read",
    "booking_availability_read",
)

MAX_WORKORDER_DEPENDENCY_IDS = 1000
MAX_WORKORDER_MARKERS = 1000


async def require_document_acl(
    user,
    complex_id,
    sources,
):
    """참조한 문서의 현재 접근 권한을 재검증한다."""

    ids = referenced_document_ids(
        [{"role": "assistant", "sources": sources}]
    )

    # 문서 ID 및 문서 목록 접근 권한 의존성만 추출
    document_ids = {
        i for i in ids
        if i > 0 or i in (
            _DOCUMENT_LISTING_ADMIN,
            _DOCUMENT_LISTING_STAFF,
        )
    }

    # 일반 채팅 및 MCP 업무 조회는 문서 ACL 검증 대상에서 제외
    if not document_ids:
        return

    def verify_documents():
        scope = {
            "document_ids": document_ids,
            "member_id": user.member_id,
            "organization_id": user.organization_id,
            "complex_id": complex_id,
            "role": user.role,
        }

        # 실제 문서 ID가 존재하는 경우에만 DB 연결
        if any(i > 0 for i in document_ids):
            with connect_database() as connection:
                return get_allowed_document_ids(
                    connection,
                    **scope,
                )

        # 문서 목록 접근 권한 의존성만 존재하는 경우
        return get_allowed_document_ids(
            None,
            **scope,
        )

    allowed_ids = await run_in_threadpool(
        verify_documents
    )

    # 참조한 문서 중 하나라도 접근할 수 없으면 요청 거부
    if not document_ids.issubset(allowed_ids):
        raise HTTPException(
            status_code=403,
            detail="Document source access changed",
        )


@dataclass(frozen=True)
class WorkOrderDependencies:
    admin_read: bool
    batches: tuple[tuple[int, ...], ...]
    my_read: bool = False
    booking_batches: tuple[tuple[int, ...], ...] = ()


def parse_workorder_marker(source: object) -> WorkOrderDependencies:
    """Parse exactly one private marker; malformed dependencies must never grant access."""

    if not isinstance(source, dict):
        raise ValueError("Invalid WorkOrder marker")

    kind = source.get("kind")
    if kind == "workorder_read" and set(source) == {"kind"}:
        return WorkOrderDependencies(True, ())

    if kind == "workorder_my_read" and set(source) == {"kind"}:
        return WorkOrderDependencies(False, (), True)

    if kind not in ("workorder_item_read", "booking_availability_read") or set(source) != {"kind", "work_order_ids"}:
        raise ValueError("Invalid WorkOrder marker")

    ids = source["work_order_ids"]
    if (not isinstance(ids, list) or not 1 <= len(ids) <= MAX_BATCH
            or any(type(i) is not int or not 0 < i <= MAX_ID for i in ids)
            or len(set(ids)) != len(ids)):
        raise ValueError("Invalid WorkOrder marker")

    if kind == "booking_availability_read":
        return WorkOrderDependencies(False, (), booking_batches=(tuple(ids),))

    return WorkOrderDependencies(False, (tuple(ids),))


def collect_workorder_dependencies(sources: object) -> WorkOrderDependencies:
    """Deduplicate across markers in first-seen order, with bounded batches.

    Scope and current grants are NOT inferred from markers. Callers must use
    the verified conversation scope and authorize every dependency separately.
    An invalid marker or exceeded limit aborts collection; never truncate.
    """

    if not isinstance(sources, list):
        raise ValueError("Invalid sources")

    admin_read = False
    my_read = False
    ids: dict[int, None] = {}
    booking_ids: dict[int, None] = {}
    marker_count = 0

    for source in sources:
        if not isinstance(source, dict):
            raise ValueError("Invalid source")

        kind = source.get("kind")
        if kind is not None and not isinstance(kind, str):
            raise ValueError("Invalid source kind")

        if kind == "mcp" and source.get("source_service") == "workorder":
            # 공개 Source 자체에서도 정확한 권한 의존성을 복원한다.
            mcp_source = McpSource.model_validate(source)
            if mcp_source.tool_name == "search_work_orders":
                dependency = WorkOrderDependencies(True, (tuple(mcp_source.resource_ids),))
            elif mcp_source.tool_name == "get_my_work_orders":
                dependency = WorkOrderDependencies(False, (tuple(mcp_source.resource_ids),), True)
            elif mcp_source.tool_name == "get_available_slots":
                item_id = int(mcp_source.resource_id.split(":", 1)[1])
                dependency = WorkOrderDependencies(False, (), booking_batches=((item_id,),))
            else:
                item_id = int(mcp_source.resource_id.split(":", 1)[1])
                dependency = WorkOrderDependencies(False, ((item_id,),))
        elif kind in _WORKORDER_KINDS:
            dependency = parse_workorder_marker(source)
        else:
            continue

        marker_count += 1
        if marker_count > MAX_WORKORDER_MARKERS:
            raise ValueError("Too many WorkOrder markers")

        admin_read |= dependency.admin_read
        my_read |= dependency.my_read

        for batch in dependency.booking_batches:
            for item in batch:
                booking_ids[item] = None

                if len(booking_ids) > MAX_WORKORDER_DEPENDENCY_IDS:
                    raise ValueError("Too many booking dependencies")

        for batch in dependency.batches:
            for item in batch:

                ids[item] = None
                if len(ids) > MAX_WORKORDER_DEPENDENCY_IDS:
                    raise ValueError("Too many WorkOrder dependencies")

    ordered = tuple(ids)
    return WorkOrderDependencies(
        admin_read,
        tuple(
            ordered[i:i + MAX_BATCH]
            for i in range(0, len(ordered), MAX_BATCH)
        ),
        my_read,
        tuple(
            tuple(booking_ids)[i:i + MAX_BATCH]
            for i in range(0, len(booking_ids), MAX_BATCH)
        )
    )



@dataclass(frozen=True)
class WorkOrderAccess:
    """Request-local decisions only; never persisted or shared across scopes."""
    admin_read: bool = False
    item_ids: frozenset[int] = frozenset()
    my_read: bool = False
    booking_ids: frozenset[int] = frozenset()


async def resolve_workorder_access(user, complex_id, access_token, sources) -> WorkOrderAccess:
    """Resolve exact dependencies. A denied batch grants none of its IDs.

    No singleton retry or fallback: the downstream endpoint is all-or-nothing.
    Authentication and availability failures abort the whole resolution.
    """

    try:
        deps = collect_workorder_dependencies(sources)
    except ValueError:
        return WorkOrderAccess()

    if user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        return WorkOrderAccess()

    if not deps.admin_read and not deps.my_read and not deps.batches and not deps.booking_batches:
        return WorkOrderAccess()

    admin_read = False
    if deps.admin_read and user.role == "ADMIN":
        try:
            await authorize_workorder_admin_read(
                user=user,
                complex_id=complex_id,
                access_token=access_token,
            )
        except HTTPException as exc:
            if exc.status_code != 403:
                raise
        else:
            admin_read = True

    my_read = False
    if deps.my_read and user.role == "TECHNICIAN":
        try:
            await authorize_workorder_my_read(
                user=user,
                complex_id=complex_id,
                access_token=access_token
            )

        except HTTPException as exc:
            if exc.status_code != 403:
                raise
        else:
            my_read = True

    allowed = set()
    for batch in deps.batches:
        try:
            await authorize_workorder_items(
                user=user,
                complex_id=complex_id,
                access_token=access_token,
                work_order_ids=list(batch),
            )
        except HTTPException as exc:
            if exc.status_code != 403:
                raise
        else:
            allowed.update(batch)

    booking_allowed = set()
    for batch in deps.booking_batches:
        try:
            await authorize_booking_availability(
                user=user,
                complex_id=complex_id,
                access_token=access_token,
                work_order_ids=list(batch),
            )

        except HTTPException as exc:
            if exc.status_code != 403:
                raise
        else:
            booking_allowed.update(batch)

    return WorkOrderAccess(
        admin_read,
        frozenset(allowed),
        my_read,
        frozenset(booking_allowed)
    )


def workorder_sources_accessible(sources, decision: WorkOrderAccess | None = None) -> bool:
    """All dependencies must be covered by independent live decisions."""

    try:
        deps = collect_workorder_dependencies(sources)
    except ValueError:
        return False

    if not deps.admin_read and not deps.my_read and not deps.batches and not deps.booking_batches:
        return True

    if decision is None:
        return False

    return (
        (not deps.admin_read or decision.admin_read is True)
        and (not deps.my_read or decision.my_read is True)
        and all(
            item in decision.item_ids
            for batch in deps.batches
            for item in batch
        )
        and all(
            item in decision.booking_ids
            for batch in deps.booking_batches
            for item in batch
        )
    )


async def require_workorder_sources(user, complex_id, access_token, sources) -> None:
    """Strict live recheck for a single result or inherited dependency set."""

    decision = await resolve_workorder_access(user, complex_id, access_token, sources)

    if not workorder_sources_accessible(sources, decision):
        raise HTTPException(403, "WorkOrder access denied")


REVOKED_MESSAGE = (
    "이 답변에 사용된 정보의 접근권한이 "
    "변경되어 내용을 표시할 수 없습니다."
)


def _valid_dependencies(source: dict) -> bool:
    """접근 권한 의존성에 포함된 ID 목록의 형식 및 허용 범위를 검증"""
    ids = source.get("ids")

    return (
        set(source) == {"kind", "ids"}
        and isinstance(ids, list)
        and bool(ids)
        and all(
            type(i) is int
            and (
                i > 0
                or i in (
                    _DOCUMENT_LISTING_ADMIN,
                    _MCP_STAFF,
                    _DOCUMENT_LISTING_STAFF,
                    INVENTORY_READ,
                    ASSET_READ,
                )
            ) for i in ids
        )
    )


def inherited_access_dependencies(sources: list[dict]) -> list[dict]:
    """ACL 검증이 완료된 Source에서 문서 및 업무별 접근 권한 의존성을 추출"""

    message = {
        "role": "assistant",
        "sources": sources,
    }

    ids = referenced_document_ids([message])

    # Source 형식 및 권한 의존성의 정합성 검증
    if (
        _MCP_STAFF in ids
        or not message_is_accessible(
            message,
            ids,
            pending_workorder=True,
        )
    ):
        raise ValueError("Invalid inherited access dependencies")

    workorder = collect_workorder_dependencies(sources)

    # 문서 접근 권한 의존성과 업무별 접근 권한 의존성을 분리
    document_ids = ids - set(_BUSINESS_MARKERS.values())
    dependencies = []

    if document_ids:
        dependencies.append(
            {
                "kind": "access_dependencies",
                "ids": sorted(document_ids),
            }
        )

    # Inventory 및 Asset 접근 권한 의존성 유지
    for kind, marker in _BUSINESS_MARKERS.items():
        if marker in ids:
            dependencies.append({"kind": kind})

    # WorkOrder 전체 조회 권한 의존성 유지
    if workorder.admin_read:
        dependencies.append({"kind": "workorder_read"})

    # 담당 WorkOrder 조회 권한 의존성 유지
    if workorder.my_read:
        dependencies.append({"kind": "workorder_my_read"})

    # 개별 WorkOrder 조회 권한 의존성 유지
    for batch in workorder.batches:
        dependencies.append(
            {
                "kind": "workorder_item_read",
                "work_order_ids": list(batch),
            }
        )

    # Booking 조회 권한 의존성 유지
    for batch in workorder.booking_batches:
        dependencies.append(
            {
                "kind": "booking_availability_read",
                "work_order_ids": list(batch),
            }
        )

    return dependencies


def referenced_document_ids(messages: list[dict]) -> set[int]:
    """과거 AI 답변에서 참조한 문서 ID 및 업무별 접근 권한 의존성 수집"""
    ids: set[int] = set()

    for message in messages:
        if message["role"] != "assistant":
            continue

        sources = message.get("sources", [])
        if not isinstance(sources, list):
            continue

        for source in sources:

            # 잘못된 출처 항목을 수집 대상에서 제외
            if not isinstance(source, dict):
                continue

            kind = source.get("kind")

            # 잘못된 Source 유형은 수집 대상에서 제외
            if kind is not None and not isinstance(kind, str):
                continue

            # WorkOrder ID는 문서 ID와 별도로 관리
            if kind in _WORKORDER_KINDS:
                continue

            # 이전 대화에서 상속된 접근 권한 의존성 수집
            if kind == "access_dependencies":

                if _valid_dependencies(source):
                    ids.update(source["ids"])

                continue

            # 기존 MCP Source의 원본 Service별 접근 권한 의존성 수집
            if kind == "mcp":
                try:
                    mcp_source = McpSource.model_validate(source)
                except ValidationError:
                    continue

                if mcp_source.source_service in _MCP_SERVICE_MARKERS:
                    ids.add(_MCP_SERVICE_MARKERS[mcp_source.source_service])
                continue

            # 업무별 접근 권한 의존성 수집
            if kind in _BUSINESS_MARKERS:
                ids.add(_BUSINESS_MARKERS[kind])
                continue

            if source.get("kind") == "document_listing":

                ids.add(
                    _DOCUMENT_LISTING_STAFF
                    if source.get("listing_role") == "TECHNICIAN"
                    else _DOCUMENT_LISTING_ADMIN
                )
                dependencies = source.get("document_ids")

                if isinstance(dependencies, list):
                    ids.update(i for i in dependencies if type(i) is int and i > 0)

                continue

            document_id = source.get("document_id")
            if type(document_id) is int and document_id > 0:
                ids.add(document_id)

    return ids


def get_allowed_document_ids(
    connection: psycopg.Connection,
    *,
    document_ids: set[int],
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
) -> set[int]:
    """현재 조직·단지와 공개 범위 및 Grant 검증"""

    if role not in ("ADMIN", "TECHNICIAN", "USER"):
        raise ValueError("Invalid document access role")

    capabilities = set()

    # 현재 Inventory 및 Asset 접근 권한을 독립적으로 적용
    if inventory_allowed and INVENTORY_READ in document_ids:
        capabilities.add(INVENTORY_READ)

    if asset_allowed and ASSET_READ in document_ids:
        capabilities.add(ASSET_READ)

    # 문서 접근 권한이 없는 경우 업무별 접근 권한만 반환
    if role == "USER" or not document_ids:
        return capabilities

    # ADMIN의 문서 목록 조회 권한
    if role == "ADMIN" and _DOCUMENT_LISTING_ADMIN in document_ids:
        capabilities.add(_DOCUMENT_LISTING_ADMIN)

    # 기존 TECHNICIAN 문서 목록 조회 권한 유지
    if role in ("ADMIN", "TECHNICIAN") and _DOCUMENT_LISTING_STAFF in document_ids:
        capabilities.add(_DOCUMENT_LISTING_STAFF)

    document_ids = {i for i in document_ids if i > 0}
    if not document_ids:
        return capabilities

    rows = connection.execute(
        """
        SELECT d.id
        FROM rag_documents AS d
        WHERE d.id = ANY(%s::bigint[])
          AND d.organization_id = %s
          AND d.complex_id IS NOT DISTINCT FROM %s
          AND d.is_active = TRUE
          AND (
              %s = 'ADMIN'
              OR d.visibility = 'COMPLEX'
              OR (
                  d.visibility = 'RESTRICTED'
                  AND EXISTS (
                      SELECT 1
                      FROM rag_document_grants AS g
                      WHERE g.document_id = d.id
                        AND g.member_id = %s
                  )
              )
          )
        """,
        (
            list(document_ids),
            organization_id,
            complex_id,
            role,
            member_id,
        ),
    ).fetchall()

    return {row[0] for row in rows} | capabilities


def message_is_accessible(
    message: dict,
    allowed_ids: set[int],
    *,
    workorder_access: WorkOrderAccess | None = None,
    pending_workorder: bool = False,
) -> bool:
    """Source 형식과 문서 및 업무별 접근 권한을 검증"""

    if message["role"] != "assistant":
        return True

    sources = message.get("sources", [])

    # 비정상 형식은 허용하지 않음
    if not isinstance(sources, list):
        return False

    # 일반 AI 답변은 문서 출처가 없을 수 있음
    if not sources:
        return True

    for source in sources:
        if not isinstance(source, dict):
            return False

        kind = source.get("kind")

        # 비정상 Source 유형은 접근 제한
        if kind is not None and not isinstance(kind, str):
            return False

        # 이전 대화에서 상속된 접근 권한 의존성 검증
        if kind == "access_dependencies":

            if not _valid_dependencies(source):
                return False

            dependencies = set(source["ids"])

            # 업무 유형을 구분할 수 없는 기존 MCP 의존성은 접근 제한
            if _MCP_STAFF in dependencies:
                return False

            if not dependencies.issubset(allowed_ids):
                return False

            continue

        # 기존 MCP Source 형식 및 업무별 접근 권한 검증
        if kind == "mcp":
            try:
                mcp_source = McpSource.model_validate(source)
            except ValidationError:
                return False

            if mcp_source.source_service == "workorder":
                try:
                    collect_workorder_dependencies(sources)
                except ValueError:
                    return False
                if not pending_workorder and not workorder_sources_accessible(sources, workorder_access):
                    return False
                continue

            marker = _MCP_SERVICE_MARKERS[mcp_source.source_service]

            if marker not in allowed_ids:
                return False

            continue

        # WorkOrder 및 Booking 접근 권한 의존성 검증
        if kind in _WORKORDER_KINDS:
            try:
                collect_workorder_dependencies(sources)
            except ValueError:
                return False

            if (
                not pending_workorder
                and not workorder_sources_accessible(
                    sources,
                    workorder_access,
                )
            ):
                return False

            continue

        # Inventory 및 Asset 접근 권한 의존성 검증
        if kind in _BUSINESS_MARKERS:

            if (
                source != {"kind": kind}
                or _BUSINESS_MARKERS[kind] not in allowed_ids
            ):
                return False

            continue

        if source.get("kind") == "document_listing":
            dependencies = source.get("document_ids")

            if (
                source.get("listing_role", "ADMIN") not in ("ADMIN", "TECHNICIAN")
                or (
                    _DOCUMENT_LISTING_STAFF
                    if source.get("listing_role") == "TECHNICIAN"
                    else _DOCUMENT_LISTING_ADMIN
                ) not in allowed_ids
                or not isinstance(dependencies, list)
                or any(
                    type(i) is not int
                    or i <= 0
                    or i not in allowed_ids
                    for i in dependencies
                )
            ):
                return False

            continue

        document_id = source.get("document_id")
        filename = source.get("filename")
        page_number = source.get("page_number")

        if type(document_id) is not int or document_id <= 0:
            return False

        if not isinstance(filename, str) or not filename:
            return False

        if type(page_number) is not int or page_number <= 0:
            return False

        if document_id not in allowed_ids:
            return False

    return True


def filter_history_messages(
    messages: list[dict],
    allowed_ids: set[int],
    *,
    pending_workorder: bool = False,
) -> list[dict]:
    """권한이 없는 AI 답변과 대응되는 사용자 질문 제외"""

    filtered = []
    index = 0

    while index + 1 < len(messages):
        user_message = messages[index]
        assistant_message = messages[index + 1]

        if (
            user_message["role"] == "user"
            and assistant_message["role"] == "assistant"
        ):
            if message_is_accessible(
                assistant_message,
                allowed_ids,
                pending_workorder=pending_workorder,
            ):
                filtered.extend([user_message, assistant_message])
            index += 2

        else:
            index += 1

    return filtered


async def filter_workorder_history(messages, *, user, complex_id, access_token):
    """Authorize DB-filtered candidate pairs outside the DB connection.

    Preserve private dependencies for inheritance; never expose unverified pairs.
    """

    sources = []
    for message in messages:
        if message["role"] == "assistant":
            sources.extend(message.get("sources", []))

    decision = await resolve_workorder_access(user, complex_id, access_token, sources)
    filtered = []
    index = 0

    while index + 1 < len(messages):
        first, second = messages[index:index + 2]

        if first["role"] == "user" and second["role"] == "assistant":
            if workorder_sources_accessible(second.get("sources", []), decision):
                filtered.extend((first, second))
            index += 2

        else:
            index += 1

    return filtered


def has_workorder_dependency(sources):
    return isinstance(sources, list) and any(
        isinstance(source, dict) and (
            source.get("kind") in _WORKORDER_KINDS
            or (source.get("kind") == "mcp" and source.get("source_service") == "workorder")
        )
        for source in sources
    )


def mask_inaccessible_messages(
    messages: list[dict],
    allowed_ids: set[int],
    *,
    workorder_access: WorkOrderAccess | None = None,
) -> list[dict]:
    """대화 조회 시 접근권한이 없는 답변 마스킹"""

    result = []

    for message in messages:
        item = dict(message)

        if not message_is_accessible(item, allowed_ids, workorder_access=workorder_access):
            # 내용과 인증 정보 없이 메시지별 마스킹 원인만 확인한다.
            sources = item.get("sources", [])
            missing = referenced_document_ids([item]) - allowed_ids
            logger.info(
                "[AI ACL] masked message=%s sequence=%s sources=%d "
                "missing_documents=%d missing_capabilities=%d workorder_allowed=%s",
                item.get("id"),
                item.get("sequence_number"),
                len(sources) if isinstance(sources, list) else -1,
                sum(i > 0 for i in missing),
                sum(i < 0 for i in missing),
                workorder_sources_accessible(sources, workorder_access),
            )
            item["content"] = REVOKED_MESSAGE
            item["sources"] = []

        else:
            # 내부 접근 권한 의존성은 외부 응답의 Source에서 제외
            item["sources"] = [
                source
                for source in item.get("sources", [])
                if source.get("kind") not in (
                    "document_listing",
                    "access_dependencies",
                    *_BUSINESS_MARKERS,
                    *_WORKORDER_KINDS,
                )
            ] if item["role"] == "assistant" else []

        result.append(item)

    return result


def mask_cached_response(
    response: dict,
    connection: psycopg.Connection,
    *,
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
    inventory_allowed: bool = False,
    asset_allowed: bool = False,
    workorder_access: WorkOrderAccess | None = None,
) -> dict:
    """저장된 멱등성 응답에 현재 문서 및 업무별 접근 권한 적용"""

    result = dict(response)
    assistant = result.get("assistant_message")

    if not isinstance(assistant, dict):
        return result

    document_ids = referenced_document_ids([assistant])

    allowed_ids = get_allowed_document_ids(
        connection,
        document_ids=document_ids,
        member_id=member_id,
        organization_id=organization_id,
        complex_id=complex_id,
        role=role,
        inventory_allowed=inventory_allowed,
        asset_allowed=asset_allowed,
    )

    masked = mask_inaccessible_messages(
        [assistant],
        allowed_ids,
        workorder_access=workorder_access,
    )

    result["assistant_message"] = masked[0]
    return result


async def effective_document_role(user, complex_id, access_token):
    """A denied document grant masks RAG history without denying ordinary chat."""
    if user.role != "ADMIN":
        return user.role

    try:
        await authorize_document_management(
            user=user,
            complex_id=complex_id,
            access_token=access_token, permission_code="AI_DOCUMENT_READ"
        )

    except HTTPException as exc:
        if exc.status_code == 403:
            return "USER"
        raise

    return "ADMIN"


async def await_access_checks(*checks):
    """독립적인 권한 검증을 동시에 실행하고 모든 결과를 확인한다."""

    results = await asyncio.gather(*checks, return_exceptions=True)

    # HTTPException과 취소를 그대로 전달하고 일부 검증 성공만으로 허용하지 않음
    for result in results:
        if isinstance(result, BaseException):
            raise result

    return results


async def require_document_sources(user, complex_id, access_token, sources):
    """문서 기반 응답의 저장 및 반환 전 현재 문서 조회 권한을 재검증"""

    if user.role != "ADMIN":
        return

    ids = referenced_document_ids(
        [{"role": "assistant", "sources": sources}]
    )

    # 문서와 관계없는 업무별 접근 권한 의존성은 제외
    if not any(
        i > 0 or i in (
            _DOCUMENT_LISTING_ADMIN,
            _DOCUMENT_LISTING_STAFF,
        )
        for i in ids
    ):
        return

    await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_READ",
    )


async def require_inventory_sources(user, complex_id, access_token, sources):
    """Inventory 기반 응답의 저장 및 반환 전 현재 조회 권한을 재검증"""

    if has_inventory_dependency(sources):
        await authorize_inventory_read(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )


async def effective_inventory_access(user, complex_id, access_token):
    if user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        return False

    try:
        await authorize_inventory_read(user=user, complex_id=complex_id, access_token=access_token)

    except HTTPException as exc:
        if exc.status_code == 403:
            return False
        raise

    return True


def has_inventory_dependency(sources):
    """Source에 Inventory 접근 권한 의존성이 포함되어 있는지 확인"""

    return INVENTORY_READ in referenced_document_ids(
        [{"role": "assistant", "sources": sources}]
    )


async def effective_cached_inventory_access(user, complex_id, access_token, response):
    assistant = response.get("assistant_message")

    if not isinstance(assistant, dict) or not has_inventory_dependency(assistant.get("sources")):
        return False

    return await effective_inventory_access(user, complex_id, access_token)


def has_asset_dependency(sources):
    """Source에 Asset 접근 권한 의존성이 포함되어 있는지 확인"""

    return ASSET_READ in referenced_document_ids(
        [{"role": "assistant", "sources": sources}]
    )


async def require_asset_sources(user, complex_id, access_token, sources):
    """Asset 기반 응답의 저장 및 반환 전 현재 조회 권한을 재검증"""

    if has_asset_dependency(sources):
        from app.api.dependencies.authorization import authorize_asset_read

        await authorize_asset_read(
            user=user,
            complex_id=complex_id,
            access_token=access_token,
        )


async def effective_asset_access(user, complex_id, access_token):
    if user.account_type != "PERSONAL" or user.role not in ("ADMIN", "TECHNICIAN"):
        return False

    try:
        await authorize_asset_read(
            user=user,
            complex_id=complex_id,
            access_token=access_token
        )

    except HTTPException as exc:
        if exc.status_code == 403:
            return False
        raise

    return True


async def effective_cached_asset_access(user, complex_id, access_token, response):
    """저장된 멱등성 응답에 포함된 Asset의 현재 접근 권한을 확인"""

    assistant = response.get("assistant_message")

    if (
        not isinstance(assistant, dict)
        or not has_asset_dependency(assistant.get("sources"))
    ):
        return False

    return await effective_asset_access(
        user,
        complex_id,
        access_token,
    )
