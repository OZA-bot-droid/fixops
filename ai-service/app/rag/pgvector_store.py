"""pgvector 검색 및 문서 색인 관련 DB 작업"""
import json
import math

import psycopg

from app.rag.document_models import DocumentChunk
from app.rag.vector_search import SearchResult
from app.rag.keyword_search import build_keyword_query
from app.core.validation import validate_complex_id, validate_positive_ids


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

    def delete_document(
        self,
        *,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
    ) -> int:
        validate_positive_ids(
            document_id,
            organization_id,
            message="Invalid document scope",
        )

        validate_complex_id(complex_id)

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
            raise ValueError("Document already exists with different metadata or is inactive")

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
            INSERT INTO rag_document_grants (document_id, member_id)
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
        embedding_model: str,
        member_id: int,
        organization_id: int,
        complex_id: int | None,
        top_k: int = 3,
        role: str,
    ) -> list[SearchResult]:

        if role not in ("ADMIN", "TECHNICIAN"):
            raise ValueError("Invalid document search role")

        if (
            not isinstance(embedding_model, str)
            or not embedding_model.strip()
        ):
            raise ValueError("Invalid embedding model")

        for value in (
                member_id,
                organization_id,
                top_k,
        ):
            if type(value) is not int or value <= 0:
                raise ValueError("Invalid search scope")

        if complex_id is not None and (
            type(complex_id) is not int
            or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        vector = serialize_vector(query_embedding)

        cursor = self.connection.execute(
            """
            WITH eligible_chunks AS MATERIALIZED (
                SELECT
                    c.document_id,
                    d.organization_id,
                    d.complex_id,
                    d.filename,
                    c.page_number,
                    c.chunk_index,
                    c.content,
                    c.embedding
                FROM rag_chunks AS c
                JOIN rag_documents AS d
                  ON d.id = c.document_id
                 AND d.organization_id = c.organization_id
                 AND d.complex_id
                     IS NOT DISTINCT FROM c.complex_id
                WHERE d.organization_id = %s
                  AND d.complex_id IS NOT DISTINCT FROM %s
                  AND d.is_active = TRUE
                  AND d.embedding_model = %s
                  AND d.embedding_dimension = %s
                  AND vector_dims(c.embedding) = %s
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
            )
            SELECT
                document_id,
                organization_id,
                complex_id,
                filename,
                page_number,
                chunk_index,
                content,
                1 - (embedding <=> %s::vector) AS score
            FROM eligible_chunks
            ORDER BY embedding <=> %s::vector, document_id, page_number, chunk_index
            LIMIT %s
            """,
            (
                organization_id,
                complex_id,
                embedding_model,
                len(query_embedding),
                len(query_embedding),
                role,
                member_id,
                vector,
                vector,
                top_k,
            ),
        )

        return _map_search_result(cursor.fetchall())

    def search_keywords_for_member(
        self,
        *,
        query: str,
        embedding_model: str,
        embedding_dimension: int,
        member_id: int,
        organization_id: int,
        complex_id: int | None,
        top_k: int = 3,
        role: str,
    ) -> list[SearchResult]:
        """현재 문서 접근 권한을 적용하여 키워드 기반 검색을 수행."""

        # 1. 검색 권한 및 검색 조건 검증
        if role not in ("ADMIN", "TECHNICIAN"):
            raise ValueError("Invalid document search role")

        if not isinstance(query, str) or not query.strip():
            raise ValueError("Query must not be empty")

        if (
            not isinstance(embedding_model, str)
            or not embedding_model.strip()
        ):
            raise ValueError("Invalid embedding model")

        validate_positive_ids(
            member_id,
            organization_id,
            top_k,
            embedding_dimension,
            message="Invalid search scope",
        )

        validate_complex_id(complex_id)

        # Full Text Search에 사용할 검색 조건 생성
        keyword_query = build_keyword_query(query)

        if not keyword_query:
            return []

        # 2. GIN 인덱스를 활용한 키워드 검색 및 문서 ACL 검증
        cursor = self.connection.execute(
            """
            WITH search_query AS (
                SELECT websearch_to_tsquery('simple', %s) AS query
            )
            SELECT
                c.document_id,
                d.organization_id,
                d.complex_id,
                d.filename,
                c.page_number,
                c.chunk_index,
                c.content,
                ts_rank_cd(
                    to_tsvector('simple', c.content),
                    q.query
                ) AS score
            FROM rag_chunks AS c
            JOIN rag_documents AS d
              ON d.id = c.document_id
             AND d.organization_id = c.organization_id
             AND d.complex_id
                 IS NOT DISTINCT FROM c.complex_id
            CROSS JOIN search_query AS q
            WHERE d.organization_id = %s
              AND d.complex_id IS NOT DISTINCT FROM %s
              AND d.is_active = TRUE
              AND d.embedding_model = %s
              AND d.embedding_dimension = %s
              AND vector_dims(c.embedding) = %s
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
              AND to_tsvector('simple', c.content) @@ q.query
            ORDER BY
                score DESC,
                c.document_id,
                c.page_number,
                c.chunk_index
            LIMIT %s
            """,
            (
                keyword_query,
                organization_id,
                complex_id,
                embedding_model,
                embedding_dimension,
                embedding_dimension,
                role,
                member_id,
                top_k,
            ),
        )

        return _map_search_result(cursor.fetchall())

    def update_embedding_identity(
        self,
        *,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
        embedding_model: str,
        embedding_dimension: int,
    ) -> None:
        if (
            not isinstance(embedding_model, str)
            or not embedding_model.strip()
        ):
            raise ValueError("Invalid embedding model")

        if (
            type(embedding_dimension) is not int
            or embedding_dimension <= 0
        ):
            raise ValueError("Invalid embedding dimension")

        cursor = self.connection.execute(
            """
            UPDATE rag_documents
            SET embedding_model = %s,
                embedding_dimension = %s
            WHERE id = %s
              AND organization_id = %s
              AND complex_id IS NOT DISTINCT FROM %s
              AND is_active = TRUE
            """,
            (
                embedding_model,
                embedding_dimension,
                document_id,
                organization_id,
                complex_id,
            ),
        )

        if cursor.rowcount != 1:
            raise ValueError("Active document not found")
