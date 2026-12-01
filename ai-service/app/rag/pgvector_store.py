"""pgvector 검색 및 문서 색인 관련 DB 작업"""
import json
import math

import psycopg

from app.rag.document_models import DocumentChunk
from app.rag.vector_search import SearchResult


# PostgreSQL에서 반환한 데이터를 프로그램 내부의 검색 결과 객체로 변환하는 모듈 내부 보조 함수
def _map_search_result(rows: list[tuple]) -> list[SearchResult]:
    return [
        SearchResult(
            chunk=DocumentChunk(
                document_id=row[0],
                organization_id=row[1],
                complex_id=row[2],
                filename=row[3],
                page_number=row[4],
                chunk_index=row[5],
                content=row[6],
            ),
            score=float(row[7]),
        )
        for row in rows
    ]


def serialize_vector(values: list[float]) -> str:
    if not values:
        raise ValueError("Embedding must not be empty")

    if any(
        isinstance(value, bool)
        or not isinstance(value, (float, int))
        or not math.isfinite(value)
        for value in values
    ):
        raise ValueError("Invalid embedding values")

    if all(value == 0 for value in values):
        raise ValueError("Zero embedding is not supported")

    return json.dumps(values)


class PgVectorStore:
    def __init__(
        self,
        connection: psycopg.Connection,
    ) -> None:
        self.connection = connection

    def insert(
        self,
        *,
        chunk: DocumentChunk,
        embedding: list[float],
    ) -> None:
        vector = serialize_vector(embedding)

        self.connection.execute(
            """
            INSERT INTO rag_chunks (
                document_id,
                organization_id,
                complex_id,
                filename,
                page_number,
                chunk_index,
                content,
                embedding
            )
            VALUES (
                %s, %s, %s, %s,
                %s, %s, %s, %s::vector
            )
            """,
            (
                chunk.document_id,
                chunk.organization_id,
                chunk.complex_id,
                chunk.filename,
                chunk.page_number,
                chunk.chunk_index,
                chunk.content,
                vector,
            ),
        )

    def search(
        self,
        *,
        query_embedding: list[float],
        organization_id: int,
        complex_id: int,
        top_k: int = 3,
    ) -> list[SearchResult]:
        if (
            isinstance(top_k, bool)
            or not isinstance(top_k, int)
            or top_k <= 0
        ):
            raise ValueError("top_k must be positive")

        if (
            isinstance(organization_id, bool)
            or not isinstance(organization_id, int)
            or organization_id <= 0
            or isinstance(complex_id, bool)
            or not isinstance(complex_id, int)
            or complex_id <= 0
        ):
            raise ValueError("Invalid search scope")

        vector = serialize_vector(query_embedding)

        cursor = self.connection.execute(
            """
            SELECT
                document_id,
                organization_id,
                complex_id,
                filename,
                page_number,
                chunk_index,
                content,
                1 - (embedding <=> %s::vector) AS score
            FROM rag_chunks
            WHERE organization_id = %s
              AND complex_id = %s
              AND vector_dims(embedding) = %s
            ORDER BY embedding <=> %s::vector
            LIMIT %s
            """,
            (
                vector,
                organization_id,
                complex_id,
                len(query_embedding),
                vector,
                top_k,
            ),
        )

        return _map_search_result(cursor.fetchall())

    def delete_document(
        self,
        *,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
    ) -> int:
        if any(
            isinstance(value, bool)
            or not isinstance(value, int)
            or value <= 0
            for value in (document_id, organization_id)
        ):
            raise ValueError("Invalid document scope")

        if complex_id is not None and (
            isinstance(complex_id, bool)
            or not isinstance(complex_id, int)
            or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        cursor = self.connection.execute(
            """
            DELETE FROM rag_chunks
            WHERE document_id = %s
              AND organization_id = %s
              AND complex_id IS NOT DISTINCT FROM %s
            """,
            (
                document_id,
                organization_id,
                complex_id,
            ),
        )

        return cursor.rowcount

    def search_authorized(
        self,
        *,
        query_embedding: list[float],
        organization_id: int,
        complex_id: int,
        allowed_document_ids: list[int],
        top_k: int = 3,
    ) -> list[SearchResult]:
        # 검색 범위 및 반환 개수 검증
        scope_values = (
            organization_id,
            complex_id,
            top_k,
        )

        if any(
            isinstance(value, bool)
            or not isinstance(value, int)
            or value <= 0
            for value in scope_values
        ):
            raise ValueError("Invalid search scope")

        if not isinstance(allowed_document_ids, list):
            raise TypeError("Invalid document permissions")

        if any(
            isinstance(document_id, bool)
            or not isinstance(document_id, int)
            or document_id <= 0
            for document_id in allowed_document_ids
        ):
            raise ValueError("Invalid document permissions")

        # 허용 문서가 없다면 DB 검색을 실행하지 않음
        if not allowed_document_ids:
            return []

        vector = serialize_vector(query_embedding)

        cursor = self.connection.execute(
            """
            SELECT
                document_id,
                organization_id,
                complex_id,
                filename,
                page_number,
                chunk_index,
                content,
                1 - (embedding <=> %s::vector) AS score
            FROM rag_chunks
            WHERE organization_id = %s
              AND complex_id = %s
              AND document_id = ANY(%s::bigint[])
              AND vector_dims(embedding) = %s
            ORDER BY embedding <=> %s::vector
            LIMIT %s
            """,
            (
                vector,
                organization_id,
                complex_id,
                allowed_document_ids,
                len(query_embedding),
                vector,
                top_k,
            ),
        )

        return _map_search_result(cursor.fetchall())

    def register_document(
        self,
        *,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
        filename: str,
        visibility: str = "RESTRICTED",
    ) -> None:
        if visibility not in ("RESTRICTED", "COMPLEX"):
            raise ValueError("Invalid visibility")

        if not filename.strip():
            raise ValueError("Invalid filename")

        if any(
            isinstance(value, bool)
            or not isinstance(value, int)
            or value <= 0
            for value in (document_id, organization_id)
        ):
            raise ValueError("Invalid document scope")

        if complex_id is not None and (
            isinstance(complex_id, bool)
            or not isinstance(complex_id, int)
            or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        self.connection.execute(
            """
            INSERT INTO rag_documents (id,
                                       organization_id,
                                       complex_id,
                                       filename,
                                       visibility)
            VALUES (%s, %s, %s, %s, %s) ON CONFLICT (id) DO NOTHING
            """,
            (
                document_id,
                organization_id,
                complex_id,
                filename,
                visibility,
            ),
        )

        row = self.connection.execute(
            """
            SELECT organization_id,
                   complex_id,
                   filename,
                   visibility,
                   is_active
            FROM rag_documents
            WHERE id = %s
            """,
            (document_id,),
        ).fetchone()

        if row != (
                organization_id,
                complex_id,
                filename,
                visibility,
                True,
        ):
            raise ValueError(
                "Document already exists with different metadata "
                "or is inactive"
            )

    def grant_document_access(
        self,
        *,
        document_id: int,
        member_id: int,
    ) -> None:
        if document_id <= 0 or member_id <= 0:
            raise ValueError("Invalid grant")

        cursor = self.connection.execute(
            """
            INSERT INTO rag_document_grants (document_id,
                                             member_id)
            SELECT id, %s
            FROM rag_documents
            WHERE id = %s
              AND is_active = TRUE ON CONFLICT DO NOTHING
            """,
            (member_id, document_id),
        )

        if cursor.rowcount == 0:
            exists = self.connection.execute(
                """
                SELECT 1
                FROM rag_document_grants
                WHERE document_id = %s
                  AND member_id = %s
                """,
                (document_id, member_id),
            ).fetchone()

            if exists is None:
                raise ValueError("Active document not found")

    def revoke_document_access(
        self,
        *,
        document_id: int,
        member_id: int,
    ) -> int:
        cursor = self.connection.execute(
            """
            DELETE
            FROM rag_document_grants
            WHERE document_id = %s
              AND member_id = %s
            """,
            (document_id, member_id),
        )

        return cursor.rowcount

    def deactivate_document(
        self,
        *,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
    ) -> int:
        """문서를 비활성화하고 해당 문서의 Chunk를 삭제한다."""

        # 1. 문서 및 조직 ID 검증
        for value in (document_id, organization_id):
            if (
                    isinstance(value, bool)
                    or not isinstance(value, int)
                    or value <= 0
            ):
                raise ValueError("Invalid document scope")

        # 2. FACTORY는 None, BUILDING은 양수 ID
        if complex_id is not None and (
                isinstance(complex_id, bool)
                or not isinstance(complex_id, int)
                or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        # 3. 비활성화와 Chunk 삭제를 하나의 트랜잭션으로 처리
        with self.connection.transaction():
            cursor = self.connection.execute(
                """
                UPDATE rag_documents
                SET is_active = FALSE
                WHERE id = %s
                  AND organization_id = %s
                  AND complex_id IS NOT DISTINCT FROM %s
                  AND is_active = TRUE
                """,
                (
                    document_id,
                    organization_id,
                    complex_id,
                ),
            )

            updated_count = cursor.rowcount

            if updated_count == 1:
                self.delete_document(
                    document_id=document_id,
                    organization_id=organization_id,
                    complex_id=complex_id,
                )

        return updated_count

    def search_for_member(
        self,
        *,
        query_embedding: list[float],
        member_id: int,
        organization_id: int,
        complex_id: int | None,
        top_k: int = 3,
        role: str,
    ) -> list[SearchResult]:

        if role not in ("ADMIN", "TECHNICIAN"):
            raise ValueError("Invalid document search role")

        # 회원, 조직, 검색 개수는 양수 정수여야 한다.
        for value in (member_id, organization_id, top_k):
            if (
                isinstance(value, bool)
                or not isinstance(value, int)
                or value <= 0
            ):
                raise ValueError("Invalid search scope")

        # FACTORY는 None, BUILDING은 양수 단지 ID를 사용한다.
        if complex_id is not None and (
            isinstance(complex_id, bool)
            or not isinstance(complex_id, int)
            or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        vector = serialize_vector(query_embedding)

        cursor = self.connection.execute(
            """
            SELECT c.document_id,
                   c.organization_id,
                   c.complex_id,
                   c.filename,
                   c.page_number,
                   c.chunk_index,
                   c.content,
                   1 - (c.embedding <=> %s::vector) AS score
            FROM rag_chunks AS c
            JOIN rag_documents AS d
              ON d.id = c.document_id
             AND d.organization_id = c.organization_id
             AND d.complex_id IS NOT DISTINCT FROM c.complex_id
            WHERE d.organization_id = %s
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
              AND vector_dims(c.embedding) = %s
            ORDER BY c.embedding <=> %s::vector
            LIMIT %s
            """,
            (
                vector,
                organization_id,
                complex_id,
                role,
                member_id,
                len(query_embedding),
                vector,
                top_k,
            ),
        )

        return _map_search_result(cursor.fetchall())
