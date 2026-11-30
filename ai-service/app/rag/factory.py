"""RAG 객체 생성 및 의존성 조립"""
import psycopg

from app.integrations.llm import get_llm
from app.rag.answer_service import RagAnswerService
from app.rag.openai_embedding import get_embedding_model
from app.rag.pgvector_store import PgVectorStore
from app.rag.retriever import RagRetriever

def create_rag_retriever(
    connection: psycopg.Connection,
) -> RagRetriever:
    """문서 검색에 필요한 객체만 생성한다."""
    return RagRetriever(
        store=PgVectorStore(connection),
        embedding_model=get_embedding_model(),
    )

def create_rag_answer_service(
    connection: psycopg.Connection,
) -> RagAnswerService:
    """독립 RAG 질의응답에 필요한 Retriever와 LLM을 생성한다."""
    return RagAnswerService(
        retriever=create_rag_retriever(connection),
        llm=get_llm(),
    )
