"""대화 이력에 포함된 RAG 문서의 현재 접근권한 검증."""

import psycopg

REVOKED_MESSAGE = (
    "이 답변에 사용된 문서의 접근권한이 "
    "변경되어 내용을 표시할 수 없습니다."
)


def referenced_document_ids(messages: list[dict]) -> set[int]:
    """과거 AI 답변에서 참조한 문서 ID를 수집한다."""
    ids: set[int] = set()

    for message in messages:
        if message["role"] != "assistant":
            continue

        for source in message.get("sources") or []:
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
    """현재 조직·단지와 공개 범위 및 Grant를 검증한다."""

    if role not in ("ADMIN", "TECHNICIAN", "USER"):
        raise ValueError("Invalid document access role")

    if role == "USER" or not document_ids:
        return set()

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

    return {row[0] for row in rows}


def message_is_accessible(
    message: dict,
    allowed_ids: set[int],
) -> bool:
    """출처가 있는 답변은 모든 문서가 접근 가능해야 한다."""

    if message["role"] != "assistant":
        return True

    sources = message.get("sources") or []

    if not sources:
        return True

    for source in sources:
        if not isinstance(source, dict):
            return False

        document_id = source.get("document_id")

        if type(document_id) is not int:
            return False

        if document_id not in allowed_ids:
            return False

    return True


def filter_history_messages(
    messages: list[dict],
    allowed_ids: set[int],
) -> list[dict]:
    """권한이 없는 AI 답변과 대응되는 사용자 질문을 제외한다."""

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
                filtered.extend(
                    [user_message, assistant_message]
                )
            index += 2
        else:
            index += 1

    return filtered


def mask_inaccessible_messages(
    messages: list[dict],
    allowed_ids: set[int],
) -> list[dict]:
    """대화 조회 시 접근권한이 없는 답변을 마스킹한다."""

    result = []

    for message in messages:
        item = dict(message)

        if not message_is_accessible(item, allowed_ids):
            item["content"] = REVOKED_MESSAGE
            item["sources"] = []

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
    """이미 저장된 멱등성 응답에도 현재 문서 권한을 적용한다."""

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
