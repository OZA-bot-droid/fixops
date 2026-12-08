from dataclasses import dataclass

from app.rag.chunker import split_document
from app.rag.pdf_extractor import PDFValidationError
from app.rag.pdf_isolation import extract_pdf_isolated as extract_pdf
from app.rag.pgvector_store import PgVectorStore
from app.rag.vector_search import (
    EmbeddingModel,
    IndexedChunk,
    build_vector_index,
)


# 처리 결과의 문서 ID, 페이지·Chunk 수, Embedding 차원 보관
# @dataclass(frozen=True) : 생성된 객체의 필드를 다른 값으로 재할당하지 못하게 함,
# 내부 객체는 불변하지 않음 => 얕은 불변성(shallow immutability)
@dataclass(frozen=True)
class IngestionResult:
    document_id: int
    page_count: int
    chunk_count: int
    embedding_dimension: int
    text_page_count: int


# DB 저장 전 준비된 문서와 Embedding 데이터를 보관
@dataclass(frozen=True)
class PreparedDocument:
    document_id: int
    organization_id: int
    complex_id: int | None
    filename: str
    page_count: int
    text_page_count: int
    indexed_chunks: list[IndexedChunk]
    embedding_dimension: int
    embedding_model: str
    visibility: str = "RESTRICTED"


class RagIngestionPipeline:
    # Store, Embedding 모델, Chunk 분할 설정 주입
    def __init__(
        self,
        *,
        store: PgVectorStore | None = None,
        embedding_model: EmbeddingModel,
        chunk_size: int = 800,
        chunk_overlap: int = 100,
    ) -> None:
        if chunk_size <= 0:
            raise ValueError("chunk_size must be positive")

        if chunk_overlap < 0 or chunk_overlap >= chunk_size:
            raise ValueError("Invalid chunk overlap")

        self.store = store
        self.embedding_model = embedding_model
        self.chunk_size = chunk_size
        self.chunk_overlap = chunk_overlap

    # PDF 추출 -> Chunk -> Embedding로 변환하는 메서드
    def prepare(
        self,
        *,
        pdf_bytes: bytes,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
        filename: str,
        visibility: str = "RESTRICTED",
    ) -> PreparedDocument:

        # 1. PDF에서 텍스트 페이지 추출
        extracted = extract_pdf(
            pdf_bytes=pdf_bytes,
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename=filename,
        )

        pages = extracted.pages
        if not pages:
            raise PDFValidationError("PDF contains no extractable text")

        # 2. 추출한 텍스트를 Chunk로 분할
        chunks = split_document(
            pages,
            chunk_size=self.chunk_size,
            chunk_overlap=self.chunk_overlap,
            model_name=self.embedding_model.model_name,
        )

        if not chunks:
            raise ValueError("No document chunks generated")

        # 3. Chunk를 Embedding으로 변환
        indexed_chunks = build_vector_index(
            chunks,
            self.embedding_model,
        )

        # 4. 전체 Embedding 차원 일치 여부 확인
        dimension = len(indexed_chunks[0].embedding)

        if any(
            len(item.embedding) != dimension
            for item in indexed_chunks
        ):
            raise ValueError("Inconsistent embedding dimensions")

        return PreparedDocument(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename=filename,
            page_count=extracted.page_count,
            text_page_count=len(pages),
            indexed_chunks=indexed_chunks,
            embedding_dimension=dimension,
            embedding_model=self.embedding_model.model_name,
            visibility=visibility,
        )

    # 준비된 데이터의 SQL 저장을 Store에 위임하는 메서드
    def persist(
        self,
        prepared: PreparedDocument,
    ) -> IngestionResult:

        if self.store is None:
            raise RuntimeError("PgVectorStore is required for persistence")

        self.store.register_document(
            document_id=prepared.document_id,
            organization_id=prepared.organization_id,
            complex_id=prepared.complex_id,
            filename=prepared.filename,
            visibility=prepared.visibility,
        )

        self.store.delete_document(
            document_id=prepared.document_id,
            organization_id=prepared.organization_id,
            complex_id=prepared.complex_id,
        )

        for item in prepared.indexed_chunks:
            self.store.insert(
                chunk=item.chunk,
                embedding=item.embedding,
            )

        self.store.update_embedding_identity(
            document_id=prepared.document_id,
            organization_id=prepared.organization_id,
            complex_id=prepared.complex_id,
            embedding_model=prepared.embedding_model,
            embedding_dimension=prepared.embedding_dimension,
        )

        return IngestionResult(
            document_id=prepared.document_id,
            page_count=prepared.page_count,
            text_page_count=prepared.text_page_count,
            chunk_count=len(prepared.indexed_chunks),
            embedding_dimension=prepared.embedding_dimension,
        )

    # 준비·저장 통합 메서드
    def ingest(
        self,
        *,
        pdf_bytes: bytes,
        document_id: int,
        organization_id: int,
        complex_id: int | None,
        filename: str,
    ) -> IngestionResult:

        if self.store is None:
            raise RuntimeError("PgVectorStore is required for ingestion")

        prepared = self.prepare(
            pdf_bytes=pdf_bytes,
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename=filename,
        )

        with self.store.connection.transaction():
            return self.persist(prepared)
