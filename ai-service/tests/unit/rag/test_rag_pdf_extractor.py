import pymupdf
import pytest

from app.rag.chunker import split_document
from app.rag.pdf_extractor import (
    PDFValidationError,
    extract_pdf_pages,
)


def create_test_pdf(
    texts: list[str],
    *,
    encrypted: bool = False,
) -> bytes:
    document = pymupdf.open()

    try:
        for text in texts:
            page = document.new_page()

            if text:
                page.insert_text(
                    (72, 72),
                    text,
                    fontsize=12,
                )

        if encrypted:
            return document.tobytes(
                encryption=pymupdf.PDF_ENCRYPT_AES_256,
                owner_pw="owner-password",
                user_pw="user-password",
            )

        return document.tobytes()
    finally:
        document.close()


def extract(pdf_bytes: bytes, **kwargs):
    options = {
        "document_id": 1,
        "organization_id": 10,
        "complex_id": 20,
        "filename": "pump_manual.pdf",
    }

    options.update(kwargs)

    return extract_pdf_pages(
        pdf_bytes=pdf_bytes,
        **options,
    )


def test_pdf_text_extraction():
    pdf_bytes = create_test_pdf([
        "Pump maintenance manual",
        "Check the filter every month",
    ])

    pages = extract(pdf_bytes)

    assert len(pages) == 2
    assert pages[0].page_number == 1
    assert pages[1].page_number == 2
    assert "Pump maintenance" in pages[0].text
    assert "Check the filter" in pages[1].text


def test_pdf_metadata_preserved():
    pdf_bytes = create_test_pdf(["Test manual"])

    pages = extract(pdf_bytes)

    assert pages[0].document_id == 1
    assert pages[0].organization_id == 10
    assert pages[0].complex_id == 20
    assert pages[0].filename == "pump_manual.pdf"


def test_pdf_empty_page_skipped():
    pdf_bytes = create_test_pdf([
        "First page",
        "",
        "Third page",
    ])

    pages = extract(pdf_bytes)

    assert len(pages) == 2
    assert pages[0].page_number == 1
    assert pages[1].page_number == 3


def test_pdf_empty_file_rejected():
    with pytest.raises(
        PDFValidationError,
        match="PDF file is empty",
    ):
        extract(b"")


def test_invalid_pdf_signature():
    with pytest.raises(
        PDFValidationError,
        match="Invalid PDF signature",
    ):
        extract(b"not a pdf")


def test_corrupted_pdf():
    with pytest.raises(PDFValidationError):
        extract(b"%PDF-1.7\ninvalid data")


def test_pdf_size_limit():
    pdf_bytes = create_test_pdf(["Test content"])

    with pytest.raises(
        PDFValidationError,
        match="PDF file is too large",
    ):
        extract(
            pdf_bytes,
            max_bytes=10,
        )


def test_pdf_page_limit():
    pdf_bytes = create_test_pdf([
        "Page one",
        "Page two",
        "Page three",
    ])

    with pytest.raises(
        PDFValidationError,
        match="PDF contains too many pages",
    ):
        extract(
            pdf_bytes,
            max_pages=2,
        )


def test_encrypted_pdf_rejected():
    pdf_bytes = create_test_pdf(
        ["Secret content"],
        encrypted=True,
    )

    with pytest.raises(
        PDFValidationError,
        match="Encrypted PDF is not supported",
    ):
        extract(pdf_bytes)


def test_pdf_to_chunks_integration():
    pdf_bytes = create_test_pdf([
        "Pump maintenance manual",
        "Filter replacement procedure",
    ])

    pages = extract(pdf_bytes)

    chunks = split_document(
        pages,
        chunk_size=50,
        chunk_overlap=10,
    )

    assert len(chunks) == 2
    assert chunks[0].page_number == 1
    assert chunks[1].page_number == 2
    assert chunks[0].document_id == 1
    assert "Pump maintenance" in chunks[0].content
