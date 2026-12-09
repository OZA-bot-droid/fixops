"""대화 이력에 포함된 RAG 문서의 현재 접근권한 검증"""

import psycopg
from pydantic import ValidationError
from app.schemas.mcp_source import McpSource

_DOCUMENT_LISTING_ADMIN = -1
_MCP_STAFF = -2
_DOCUMENT_LISTING_STAFF = -3

REVOKED_MESSAGE = (
    "이 답변에 사용된 정보의 접근권한이 "
    "변경되어 내용을 표시할 수 없습니다."
)


def _valid_dependencies(source: dict) -> bool:
    """접근 권한 의존성에 포함된 ID 목록의 형식 및 허용 범위를 검증"""
    ids = source.get("ids")

    return (
        isinstance(ids, list)
        and bool(ids)
        and all(
            type(i) is int
            and (
                i > 0 or i in (-1, -2, -3)
            ) for i in ids
        )
    )


def inherited_access_dependencies(sources: list[dict]) -> list[dict]:
    """ACL 검증이 완료된 Source에서 문서 접근 권한 의존성을 추출하고 내부 관리 형식으로 변환"""

    ids = referenced_document_ids([{"role": "assistant", "sources": sources}])
    if not message_is_accessible({"role": "assistant", "sources": sources}, ids):
        raise ValueError("Invalid inherited access dependencies")

    return [
        {
            "kind": "access_dependencies",
            "ids": sorted(ids)
        }
    ] if ids else []


def referenced_document_ids(messages: list[dict]) -> set[int]:
    """과거 AI 답변에서 참조한 문서 ID 수집"""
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

            if source.get("kind") == "access_dependencies":

                if _valid_dependencies(source):
                    ids.update(source["ids"])

                continue

            if source.get("kind") == "mcp":
                ids.add(_MCP_STAFF)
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
) -> set[int]:
    """현재 조직·단지와 공개 범위 및 Grant 검증"""

    if role not in ("ADMIN", "TECHNICIAN", "USER"):
        raise ValueError("Invalid document access role")

    if role == "USER" or not document_ids:
        return set()

    capabilities = (
        {_DOCUMENT_LISTING_ADMIN}
        if role == "ADMIN" and _DOCUMENT_LISTING_ADMIN in document_ids
        else set()
    )

    if role in ("ADMIN", "TECHNICIAN") and _MCP_STAFF in document_ids:
        capabilities.add(_MCP_STAFF)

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
) -> bool:
    """출처 형식과 문서 접근권한을 모두 확인"""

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

        if source.get("kind") == "access_dependencies":

            if not _valid_dependencies(source) or not set(source["ids"]).issubset(allowed_ids):
                return False

            continue

        if source.get("kind") == "mcp":
            if _MCP_STAFF not in allowed_ids:
                return False

            try:
                McpSource.model_validate(source)
            except ValidationError:
                return False

            continue

        if source.get("kind") == "document_listing":
            dependencies = source.get("document_ids")

            if (
                source.get("listing_role", "ADMIN") not in ("ADMIN", "TECHNICIAN")
                or (_DOCUMENT_LISTING_STAFF if source.get("listing_role") == "TECHNICIAN" else _DOCUMENT_LISTING_ADMIN) not in allowed_ids
                or not isinstance(dependencies, list)
                or any(type(i) is not int or i <= 0 or i not in allowed_ids
                       for i in dependencies)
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
            ):
                filtered.extend([user_message, assistant_message])
            index += 2
        else:
            index += 1

    return filtered


def mask_inaccessible_messages(
    messages: list[dict],
    allowed_ids: set[int],
) -> list[dict]:
    """대화 조회 시 접근권한이 없는 답변 마스킹"""

    result = []

    for message in messages:
        item = dict(message)

        if not message_is_accessible(item, allowed_ids):
            item["content"] = REVOKED_MESSAGE
            item["sources"] = []

        else:
            item["sources"] = [
                source
                for source in item.get("sources", [])
                if source.get("kind") not in ("document_listing", "access_dependencies")
            ]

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
) -> dict:
    """이미 저장된 멱등성 응답에도 현재 문서 권한 적용"""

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
    )

    masked = mask_inaccessible_messages(
        [assistant],
        allowed_ids,
    )

    result["assistant_message"] = masked[0]
    return result
