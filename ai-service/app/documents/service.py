"""문서 업로드 및 목록 조회의 처리 흐름"""
import psycopg

from app.db.connection import connect_database
from app.db.repositories import document_repository as repo
from app.rag.ingestion_pipeline import RagIngestionPipeline
from app.rag.openai_embedding import get_embedding_model
from app.rag.pgvector_store import PgVectorStore, serialize_vector


class DocumentReindexConflict(Exception):
    """재색인 도중 원본 Chunk 또는 문서 상태가 변경됨."""

def save_pdf_document(
    *,
    pdf_bytes: bytes,       # 업로드된 pdf 원본
    filename: str,          # pdf 파일명
    organization_id: int,   # 소속 조직 범위
    complex_id: int | None, # 문서가 속한 id
    member_id: int,         # 업로드 사용자, Grant 대상
    visibility: str = "RESTRICTED",
) -> dict:
    """PDF 준비와 DB 저장을 분리"""

    # 1. 문서 ID 생성: 짧은 DB 연결
    with connect_database() as connection:
        row = connection.execute(
            """
            SELECT nextval(pg_get_serial_sequence('rag_documents', 'id'))
            """
        ).fetchone()

        if row is None:
            raise RuntimeError("Document ID generation failed")

        document_id = row[0]

    # 2. PDF 추출 및 Embedding: DB 연결 없음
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

    # 3. 색인 저장과 Grant 부여: 하나의 트랜잭션
    with connect_database() as connection:
        store = PgVectorStore(connection)

        persistence_pipeline = RagIngestionPipeline(
            store=store,
            embedding_model=embedding_model,
        )

        result = persistence_pipeline.persist(prepared)

        store.grant_document_access(
            document_id=result.document_id,
            member_id=member_id,
        )

    return {
        "document_id": result.document_id,
        "filename": filename,
        "page_count": result.page_count,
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
) -> list[dict]:

    params = {
        "organization_id": organization_id,
        "complex_id": complex_id,
        "member_id": member_id,
    }

    if limit is not None:
        params["limit"] = limit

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
        # 1. 문서 범위·Grant 검증 및 행 잠금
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

    # 자기 자신의 Grant를 회수하면
    # 문서 관리권까지 잃을 수 있으므로 제한
    if actor_member_id == target_member_id:
        raise ValueError(
            "Cannot revoke your own document grant"
        )

    with connect_database() as connection:
        # 1. 문서 범위 및 관리자의 Grant 확인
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


def reindex_pdf_document(
    *,
    document_id: int,
    organization_id: int,
    complex_id: int | None,
    member_id: int,
) -> dict | None:
    """저장된 Chunk의 Embedding을 새로 생성한다."""

    params = {
        "document_id": document_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
        "member_id": member_id,
    }

    # 1. 짧은 DB 연결로 현재 Chunk 읽기
    with connect_database() as connection:
        original = repo.list_reindexable_chunks(
            connection,
            **params,
        )

    if not original:
        return None

    # 2. 외부 Embedding 생성 중에는 DB 연결을 점유하지 않음
    embedding_model = get_embedding_model()
    texts = [content for _, content in original]
    vectors = embedding_model.embed_documents(texts)

    if len(vectors) != len(original):
        raise ValueError("Embedding count mismatch")

    # 벡터 전체를 검증한 다음 DB 변경 시작
    serialized_vectors = [
        serialize_vector(vector)
        for vector in vectors
    ]

    dimension = len(vectors[0])

    if any(len(vector) != dimension for vector in vectors):
        raise ValueError("Inconsistent embedding dimensions")

    # 3. DB에서 문서 권한과 Chunk 상태 재검증
    with connect_database() as connection, connection.transaction():
        manageable = repo.lock_manageable_document(
            connection,
            **params,
        )

        if not manageable:
            return None

        current = repo.list_reindexable_chunks(
            connection,
            **params,
        )

        if current != original:
            raise DocumentReindexConflict("Document chunks changed during reindex")

        # 4. 같은 트랜잭션에서 모든 Embedding 갱신
        for (chunk_id, _), vector in zip(
            original,
            serialized_vectors,
            strict=True,
        ):
            cursor = connection.execute(
                """
                UPDATE rag_chunks
                SET embedding = %s::vector
                WHERE id = %s
                  AND document_id = %s
                  AND organization_id = %s
                  AND complex_id IS NOT DISTINCT FROM %s
                """,
                (
                    vector,
                    chunk_id,
                    document_id,
                    organization_id,
                    complex_id,
                ),
            )

            if cursor.rowcount != 1:
                raise DocumentReindexConflict("Document chunks changed during reindex")

    return {
        "document_id": document_id,
        "chunk_count": len(original),
        "embedding_dimension": dimension,
    }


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
            SET visibility = %s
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
