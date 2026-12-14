"""문서 업로드 및 목록 조회의 처리 흐름"""
from collections.abc import Callable
from hashlib import sha256
from uuid import uuid4

import psycopg

from app.db.connection import connect_database
from app.db.repositories import document_repository as repo
from app.rag.ingestion_pipeline import RagIngestionPipeline
from app.rag.openai_embedding import get_embedding_model
from app.rag.pgvector_store import PgVectorStore


class DuplicateDocumentError(Exception):
    """동일한 범위에 같은 원본 PDF가 이미 등록되어 있음."""


def save_pdf_document(
    *,
    pdf_bytes: bytes,
    filename: str,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
    visibility: str = "RESTRICTED",
    before_persist: Callable[[], None] | None = None,
) -> dict:
    """PDF 중복 검사, 준비 및 DB 저장 분리"""

    # 1. PDF 원본의 SHA-256 해시 생성
    content_hash = sha256(pdf_bytes).hexdigest()

    # 2. 중복 문서 사전 검사 및 문서 ID 생성
    with connect_database() as connection:
        duplicate = connection.execute(
            """
            SELECT 1
            FROM rag_documents
            WHERE organization_id = %s
              AND complex_id IS NOT DISTINCT FROM %s
              AND content_hash = %s
              AND is_active = TRUE
            LIMIT 1
            """,
            (
                organization_id,
                complex_id,
                content_hash,
            ),
        ).fetchone()

        if duplicate is not None:
            raise DuplicateDocumentError("PDF already uploaded in this scope")

        row = connection.execute(
            """
            SELECT nextval(
                pg_get_serial_sequence('rag_documents', 'id')
            )
            """
        ).fetchone()

        if row is None:
            raise RuntimeError("Document ID generation failed")

        document_id = row[0]

    # 3. PDF 추출 및 Embedding: DB 연결 없음
    embedding_model = get_embedding_model()

    preparation_pipeline = RagIngestionPipeline(
        embedding_model=embedding_model,
    )

    prepared = preparation_pipeline.prepare(
        pdf_bytes=pdf_bytes,
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename=filename,
        visibility=visibility,
    )

    # DB 저장 전 필요한 접근 권한 재검증
    if before_persist is not None:
        before_persist()

    # 4. 문서, Chunk, 메타데이터, Grant를 원자적으로 저장
    try:
        with connect_database() as connection:
            store = PgVectorStore(connection)

            persistence_pipeline = RagIngestionPipeline(
                store=store,
                embedding_model=embedding_model,
            )

            result = persistence_pipeline.persist(prepared)

            cursor = connection.execute(
                """
                UPDATE rag_documents
                SET content_hash = %s,
                    page_count = %s,
                    text_page_count = %s,
                    created_at = statement_timestamp(),
                    updated_at = statement_timestamp(),
                    indexed_at = statement_timestamp()
                WHERE id = %s
                  AND organization_id = %s
                  AND complex_id IS NOT DISTINCT FROM %s
                  AND is_active = TRUE
                """,
                (
                    content_hash,
                    result.page_count,
                    result.text_page_count,
                    document_id,
                    organization_id,
                    complex_id,
                ),
            )

            if cursor.rowcount != 1:
                raise RuntimeError("Document metadata update failed")

            store.grant_document_access(
                document_id=result.document_id,
                member_id=member_id,
            )
            operation_id = uuid4()
            connection.execute(
                """INSERT INTO notification_index_proofs(operation_id,document_id,requester_member_id,indexed_at)
                   SELECT %s,id,%s,indexed_at FROM rag_documents WHERE id=%s""",
                (operation_id, member_id, result.document_id),
            )
            connection.execute(
                """INSERT INTO ai_notification_outbox(event_id,document_id,organization_id,complex_id,requester_member_id,occurred_at)
                   SELECT p.operation_id,d.id,d.organization_id,d.complex_id,p.requester_member_id,p.indexed_at
                   FROM notification_index_proofs p JOIN rag_documents d ON d.id=p.document_id
                   WHERE p.operation_id=%s""",
                (operation_id,),
            )

    except psycopg.errors.UniqueViolation as exc:
        if (
            exc.diag.constraint_name
            == "uq_rag_documents_active_content"
        ):
            raise DuplicateDocumentError("PDF already uploaded in this scope") from exc

        raise

    return {
        "document_id": result.document_id,
        "filename": filename,
        "page_count": result.page_count,
        "text_page_count": result.text_page_count,
        "chunk_count": result.chunk_count,
        "embedding_dimension": result.embedding_dimension,
    }


def list_documents(
    connection: psycopg.Connection,
    *,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
    limit: int | None = None,
    cursor: int | None = None,
) -> list[dict]:

    params = {
        "organization_id": organization_id,
        "complex_id": complex_id,
        "member_id": member_id,
    }

    if limit is not None:
        params["limit"] = limit
    if cursor is not None:
        params["cursor"] = cursor

    return repo.list_accessible_documents(
        connection,
        **params
    )


def deactivate_pdf_document(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
) -> bool:
    """권한이 확인된 문서만 비활성화한다."""

    with connect_database() as connection:
        # 1. 문서 범위 및 활성 상태 검증, 행 잠금
        manageable = repo.lock_manageable_document(
            connection,
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            member_id=member_id,
        )

        if not manageable:
            return False

        # 2. 같은 트랜잭션에서 비활성화·청크 삭제
        store = PgVectorStore(connection)

        updated = store.deactivate_document(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
        )

        if updated != 1:
            raise RuntimeError("Document state changed during deactivation")

        connection.execute(
            """
            UPDATE rag_documents
            SET deleted_at = statement_timestamp(),
                updated_at = statement_timestamp()
            WHERE id = %s
            """,
            (document_id,),
        )

    return True


def revoke_pdf_document_grant(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int | None,
    actor_member_id: int,
    target_member_id: int,
) -> bool:
    """관리자가 대상 회원의 문서 접근권한을 회수한다."""

    with connect_database() as connection:
        # 1. 문서 범위 및 활성 상태 검증
        # FOR UPDATE로 문서 행 잠금
        manageable = repo.lock_manageable_document(
            connection,
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            member_id=actor_member_id,
        )

        if not manageable:
            return False

        # 2. 같은 트랜잭션에서 대상 회원 Grant 삭제
        return repo.revoke_document_grant(
            connection,
            document_id=document_id,
            target_member_id=target_member_id,
        )


def update_pdf_document_visibility(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int | None,
    visibility: str,
) -> bool:
    """활성 문서의 AI 검색 공개 범위를 변경한다."""

    if visibility not in ("RESTRICTED", "COMPLEX"):
        raise ValueError("Invalid document visibility")

    with connect_database() as connection:
        row = connection.execute(
            """
            UPDATE rag_documents
            SET visibility = %s,
                updated_at = clock_timestamp()
            WHERE id = %s
              AND organization_id = %s
              AND complex_id IS NOT DISTINCT FROM %s
              AND is_active = TRUE
            RETURNING id
            """,
            (
                visibility,
                document_id,
                organization_id,
                complex_id,
            ),
        ).fetchone()

        return row is not None
