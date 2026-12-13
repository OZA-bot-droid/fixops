"""문서 메타데이터 SQL 조회"""
import psycopg
from psycopg.rows import dict_row

from app.core.validation import validate_complex_id, validate_positive_ids


def list_accessible_documents(
    connection: psycopg.Connection,
    *,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
    limit: int | None = None,
    cursor: int | None = None,
) -> list[dict]:
    """검증된 ADMIN의 조직·단지 범위에 속한 활성 문서 조회."""

    validate_positive_ids(
        organization_id,
        member_id,
        message="Invalid document scope",
    )

    validate_complex_id(complex_id)

    if limit is not None and (
        isinstance(limit, bool)
        or not isinstance(limit, int)
        or not 1 <= limit <= 101
    ):
        raise ValueError("Invalid document list limit")

    if cursor is not None and (type(cursor) is not int or cursor <= 0):
        raise ValueError("Invalid document cursor")

    query = """
        SELECT
            d.id AS document_id,
            d.filename,
            d.visibility
        FROM rag_documents AS d
        WHERE d.organization_id = %s
          AND d.complex_id IS NOT DISTINCT FROM %s
          AND d.is_active = TRUE
        ORDER BY d.id DESC
    """

    params = [organization_id, complex_id]

    if cursor is not None:
        query = query.replace("ORDER BY d.id DESC", "AND d.id < %s ORDER BY d.id DESC")
        params.append(cursor)

    if limit is not None:
        query += " LIMIT %s"
        params.append(limit)

    with connection.cursor(row_factory=dict_row) as db_cursor:
        db_cursor.execute(query, tuple(params))
        return db_cursor.fetchall()


def list_searchable_documents(
    connection: psycopg.Connection,
    *,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
    limit: int = 101,
) -> list[dict]:
    """현재 회원에게 검색이 허용된 활성 PDF 목록."""

    for value in (organization_id, member_id, limit):
        if (
            type(value) is not int
            or value <= 0
        ):
            raise ValueError("Invalid document scope")

    if complex_id is not None and (
        type(complex_id) is not int
        or complex_id <= 0
    ):
        raise ValueError("Invalid complex scope")

    if limit > 101:
        raise ValueError("Invalid document list limit")

    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            SELECT
                d.id AS document_id,
                d.filename,
                d.visibility
            FROM rag_documents AS d
            WHERE d.organization_id = %s
              AND d.complex_id IS NOT DISTINCT FROM %s
              AND d.is_active = TRUE
              AND (
                  d.visibility = 'COMPLEX'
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
            ORDER BY d.id DESC
            LIMIT %s
            """,
            (
                organization_id,
                complex_id,
                member_id,
                limit,
            ),
        )

        return cursor.fetchall()


def lock_manageable_document(
    connection: psycopg.Connection,
    *,
    document_id: int,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
) -> bool:
    """관리 가능한 활성 문서의 행을 잠그고 존재 여부를 반환한다."""

    if any(
        isinstance(value, bool)
        or not isinstance(value, int)
        or value <= 0
        for value in (document_id, organization_id, member_id)
    ):
        raise ValueError("Invalid document scope")

    if complex_id is not None and (
        isinstance(complex_id, bool)
        or not isinstance(complex_id, int)
        or complex_id <= 0
    ):
        raise ValueError("Invalid complex scope")

    row = connection.execute(
        """
        SELECT d.id
        FROM rag_documents AS d
        WHERE d.id = %s
          AND d.organization_id = %s
          AND d.complex_id IS NOT DISTINCT FROM %s
          AND d.is_active = TRUE
        FOR UPDATE OF d
        """,
        (
            document_id,
            organization_id,
            complex_id,
        ),
    ).fetchone()

    return row is not None


def revoke_document_grant(
    connection: psycopg.Connection,
    *,
    document_id: int,
    target_member_id: int,
) -> bool:
    """특정 문서의 회원 Grant를 회수한다.

    호출 전 lock_manageable_document()로
    관리자 권한 및 문서 범위를 검증해야 한다.
    """

    if any(
        isinstance(value, bool)
        or not isinstance(value, int)
        or value <= 0
        for value in (document_id, target_member_id)
    ):
        raise ValueError("Invalid document grant")

    cursor = connection.execute(
        """
        DELETE FROM rag_document_grants
        WHERE document_id = %s
          AND member_id = %s
        """,
        (document_id, target_member_id),
    )

    return cursor.rowcount == 1
