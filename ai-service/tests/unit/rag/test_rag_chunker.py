import pytest

from app.rag.chunker import (
    split_document,
    split_document_page,
)
from app.rag.document_models import DocumentPage


@pytest.fixture
def sample_page():
    return DocumentPage(
        document_id=1,
        organization_id=10,
        complex_id=20,
        filename="pump_manual.pdf",
        page_number=1,
        text="A" * 1500,
    )


def test_split_document_page(sample_page):
    chunks = split_document_page(
        sample_page,
        chunk_size=800,
        chunk_overlap=100,
    )

    assert len(chunks) == 2
    assert len(chunks[0].content) == 800
    assert len(chunks[1].content) == 800

    assert chunks[0].chunk_index == 0
    assert chunks[1].chunk_index == 1


def test_chunk_metadata_preserved(sample_page):
    chunks = split_document_page(sample_page)

    for chunk in chunks:
        assert chunk.document_id == 1
        assert chunk.organization_id == 10
        assert chunk.complex_id == 20
        assert chunk.filename == "pump_manual.pdf"
        assert chunk.page_number == 1


def test_chunk_overlap():
    page = DocumentPage(
        document_id=1,
        organization_id=10,
        complex_id=20,
        filename="test.pdf",
        page_number=1,
        text="abcdefghij",
    )

    chunks = split_document_page(
        page,
        chunk_size=6,
        chunk_overlap=2,
    )

    assert chunks[0].content == "abcdef"
    assert chunks[1].content == "efghij"


def test_empty_page_text():
    page = DocumentPage(
        document_id=1,
        organization_id=10,
        complex_id=20,
        filename="test.pdf",
        page_number=1,
        text="   ",
    )

    chunks = split_document_page(page)

    assert chunks == []


@pytest.mark.parametrize(
    "chunk_size, chunk_overlap",
    [
        (0, 0),
        (-1, 0),
        (100, -1),
        (100, 100),
        (100, 101),
    ],
)
def test_invalid_chunk_settings(
    sample_page,
    chunk_size,
    chunk_overlap,
):
    with pytest.raises(ValueError):
        split_document_page(
            sample_page,
            chunk_size=chunk_size,
            chunk_overlap=chunk_overlap,
        )


def test_multiple_pages():
    pages = [
        DocumentPage(
            document_id=1,
            organization_id=10,
            complex_id=20,
            filename="test.pdf",
            page_number=1,
            text="First page",
        ),
        DocumentPage(
            document_id=1,
            organization_id=10,
            complex_id=20,
            filename="test.pdf",
            page_number=2,
            text="Second page",
        ),
    ]

    chunks = split_document(pages)

    assert len(chunks) == 2
    assert chunks[0].page_number == 1
    assert chunks[1].page_number == 2
    assert chunks[0].content == "First page"
    assert chunks[1].content == "Second page"