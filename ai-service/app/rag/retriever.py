from app.db.connection import connect_database
from app.observability.spans import operation_span
from app.rag.evidence_validation import filter_keyword_evidence
from app.rag.hybrid_search import reciprocal_rank_fusion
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
    """접근 가능한 문서를 Hybrid Search로 검색하고 상위 검색 결과 반환"""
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

    # 최종 반환 개수와 검색 후보 개수를 구분
    candidate_k = max(top_k, 10)

    model = get_embedding_model()

    with operation_span("rag.embed"):
        embedding = model.embed_query(query)

    with operation_span("rag.search"), connect_database() as connection:
        store = PgVectorStore(connection)

        # 1. 의미 기반 Vector Search
        vector_results = store.search_for_member(
            query_embedding=embedding,
            embedding_model=model.model_name,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            top_k=candidate_k,
        )

        # 2. 단어 기반 Keyword Search
        keyword_results = store.search_keywords_for_member(
            query=query,
            embedding_model=model.model_name,
            embedding_dimension=len(embedding),
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            role=role,
            top_k=candidate_k,
        )

    # 3. Vector Search의 코사인 유사도 검증
    vector_results = filter_relevant_results(
        vector_results,
        min_score=min_score,
    )

    # 4. 키워드 기반 검색 결과의 유효성 및 근거 검증
    keyword_results = filter_keyword_evidence(
        query=query,
        vector_results=vector_results,
        keyword_results=keyword_results,
    )

    # 5. RRF 기반 검색 순위 결합
    return reciprocal_rank_fusion(
        vector_results=vector_results,
        keyword_results=keyword_results,
        top_k=top_k,
    )


class RagRetriever:
    def __init__(
        self,
        *,
        store: PgVectorStore,
        embedding_model: EmbeddingModel,
    ) -> None:
        self.store = store
        self.embedding_model = embedding_model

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
            embedding_model=self.embedding_model.model_name,
            member_id=member_id,
            organization_id=organization_id,
            complex_id=complex_id,
            top_k=top_k,
            role=role,
        )
