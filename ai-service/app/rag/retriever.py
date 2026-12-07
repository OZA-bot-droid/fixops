from app.db.connection import connect_database
from app.rag.openai_embedding import get_embedding_model
from app.rag.pgvector_store import PgVectorStore
from app.rag.vector_search import (
    EmbeddingModel,
    SearchResult,
    filter_relevant_results,
)


def retrieve_member_evidence(
    *,
    query: str,
    member_id: int,
    organization_id: int,
    complex_id: int | None,
    role: str,
    top_k: int = 3,
    min_score: float,
) -> list[SearchResult]:
    """Search authorized evidence without holding a DB connection during embedding."""
    if role not in ("ADMIN", "TECHNICIAN"):
        raise ValueError("Invalid document search role")

    if not isinstance(query, str) or not query.strip():
        raise ValueError("Query must not be empty")

    for value in (member_id, organization_id, top_k):
        if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
            raise ValueError("Invalid search scope")

    if complex_id is not None and (
        isinstance(complex_id, bool)
        or not isinstance(complex_id, int)
        or complex_id <= 0
    ):
        raise ValueError("Invalid complex scope")

    embedding = get_embedding_model().embed_query(query)

    with connect_database() as connection:
        results = PgVectorStore(connection).search_for_member(
            query_embedding=embedding,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            top_k=top_k,
        )

    return filter_relevant_results(results, min_score=min_score)


class RagRetriever:
    def __init__(
        self,
        *,
        store: PgVectorStore,
        embedding_model: EmbeddingModel,
    ) -> None:
        self.store = store
        self.embedding_model = embedding_model

    def retrieve(
        self,
        *,
        query: str,
        organization_id: int,
        complex_id: int,
        allowed_document_ids: list[int],
        top_k: int = 3,
    ) -> list[SearchResult]:
        if not query.strip():
            raise ValueError("Query must not be empty")

        if top_k <= 0:
            raise ValueError("top_k must be positive")

        # 권한 목록이 비어 있으면 모델 호출도 하지 않음
        if not allowed_document_ids:
            return []

        # 1. 사용자 질문을 벡터로 변환
        query_embedding = self.embedding_model.embed_query(
            query
        )

        # 2. 조직·단지·문서 범위를 적용해 DB 검색
        results = self.store.search_authorized(
            query_embedding=query_embedding,
            organization_id=organization_id,
            complex_id=complex_id,
            allowed_document_ids=allowed_document_ids,
            top_k=top_k,
        )

        # 3. 유사도가 높은 검색 결과 반환
        return results

    def retrieve_for_member(
        self,
        *,
        query: str,
        member_id: int,
        organization_id: int,
        complex_id: int | None,
        top_k: int = 3,
        role: str,
    ) -> list[SearchResult]:
        if not query.strip():
            raise ValueError("Query must not be empty")

        for value in (member_id, organization_id, top_k):
            if (
                isinstance(value, bool)
                or not isinstance(value, int)
                or value <= 0
            ):
                raise ValueError("Invalid search scope")

        if complex_id is not None and (
            isinstance(complex_id, bool)
            or not isinstance(complex_id, int)
            or complex_id <= 0
        ):
            raise ValueError("Invalid complex scope")

        query_embedding = self.embedding_model.embed_query(query)

        return self.store.search_for_member(
            query_embedding=query_embedding,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            top_k=top_k,
            role=role,
        )
