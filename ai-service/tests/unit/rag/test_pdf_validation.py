import pymupdf
import pytest

from app.rag.ingestion_pipeline import RagIngestionPipeline
from app.rag.pdf_extractor import (
    PDFValidationError,
    extract_pdf_pages,
)


class FakeEmbeddingModel:
    """외부 API 없이 테스트하는 가짜 Embedding 모델."""

    model_name = "text-embedding-3-small"

    def embed_documents(
        self,
        texts: list[str],
    ) -> list[list[float]]:
        return [[1.0, 0.0, 0.0] for _ in texts]

    def embed_query(self, text: str) -> list[float]:
        return [1.0, 0.0, 0.0]


def create_pdf(text: str | None = None) -> bytes:
    """테스트용 PDF를 메모리에서 생성한다."""

    with pymupdf.open() as document:
        page = document.new_page()

        if text:
            page.insert_text(
                (50, 50),
                text,
            )

        return document.tobytes()


def pdf_params(pdf_bytes: bytes) -> dict:
    return {
        "pdf_bytes": pdf_bytes,
        "document_id": 1,
        "organization_id": 1,
        "complex_id": None,
        "filename": "manual.pdf",
    }


def test_valid_pdf_extracts_text():
    pages = extract_pdf_pages(
        **pdf_params(create_pdf("Pump maintenance"))
    )

    assert len(pages) == 1
    assert pages[0].page_number == 1
    assert "Pump maintenance" in pages[0].text


def test_pdf_without_extractable_text():
    pipeline = RagIngestionPipeline(
        embedding_model=FakeEmbeddingModel(),
    )

    with pytest.raises(
        PDFValidationError,
        match="PDF contains no extractable text",
    ):
        pipeline.prepare(
            **pdf_params(create_pdf())
        )


def test_valid_pdf_generates_chunks():
    pipeline = RagIngestionPipeline(
        embedding_model=FakeEmbeddingModel(),
    )

    prepared = pipeline.prepare(
        **pdf_params(
            create_pdf("Pump maintenance instructions")
        )
    )

    assert prepared.page_count == 1
    assert len(prepared.indexed_chunks) >= 1
    assert prepared.embedding_dimension == 3
