import pytest

from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import serialize_vector
from app.rag.vector_search import (
    build_vector_index,
    cosine_similarity,
    search_similar_chunks,
)
from tests.helpers.mock_embedding import MockEmbedding


@pytest.fixture
def sample_chunks():
    texts = [
        "펌프 점검 방법",
        "엘리베이터 안전 검사",
        "펌프 필터 교체 방법",
    ]

    return [
        DocumentChunk(
            document_id=1,
            organization_id=10,
            complex_id=20,
            filename="manual.pdf",
            page_number=index + 1,
            chunk_index=index,
            content=text,
        )
        for index, text in enumerate(texts)
    ]


@pytest.fixture
def embedding_model():
    return MockEmbedding(
        vectors={
            "펌프 점검 방법": [1.0, 0.0, 0.0],
            "엘리베이터 안전 검사": [0.0, 1.0, 0.0],
            "펌프 필터 교체 방법": [0.9, 0.1, 0.0],
            "펌프는 어떻게 점검하나요?": [1.0, 0.0, 0.0],
            "엘리베이터 검사": [0.0, 1.0, 0.0],
        }
    )


def test_mock_embedding(embedding_model):
    vector = embedding_model.embed_query(
        "펌프 점검 방법"
    )

    assert vector == [1.0, 0.0, 0.0]


def test_mock_embedding_documents(embedding_model):
    vectors = embedding_model.embed_documents(
        [
            "펌프 점검 방법",
            "엘리베이터 안전 검사",
        ]
    )

    assert len(vectors) == 2
    assert vectors[0] == [1.0, 0.0, 0.0]
    assert vectors[1] == [0.0, 1.0, 0.0]


def test_cosine_similarity():
    assert cosine_similarity(
        [1.0, 0.0],
        [1.0, 0.0],
    ) == pytest.approx(1.0)

    assert cosine_similarity(
        [1.0, 0.0],
        [0.0, 1.0],
    ) == pytest.approx(0.0)


def test_build_vector_index(
    sample_chunks,
    embedding_model,
):
    indexed = build_vector_index(
        sample_chunks,
        embedding_model,
    )

    assert len(indexed) == 3
    assert indexed[0].embedding == [1.0, 0.0, 0.0]
    assert indexed[0].chunk.document_id == 1


def test_search_similar_chunks(
    sample_chunks,
    embedding_model,
):
    indexed = build_vector_index(
        sample_chunks,
        embedding_model,
    )

    results = search_similar_chunks(
        query="펌프는 어떻게 점검하나요?",
        indexed_chunks=indexed,
        embedding_model=embedding_model,
        top_k=2,
    )

    assert len(results) == 2
    assert results[0].chunk.content == "펌프 점검 방법"
    assert results[1].chunk.content == "펌프 필터 교체 방법"
    assert results[0].score >= results[1].score


def test_search_metadata_preserved(
    sample_chunks,
    embedding_model,
):
    indexed = build_vector_index(
        sample_chunks,
        embedding_model,
    )

    results = search_similar_chunks(
        query="펌프는 어떻게 점검하나요?",
        indexed_chunks=indexed,
        embedding_model=embedding_model,
        top_k=1,
    )

    chunk = results[0].chunk

    assert chunk.document_id == 1
    assert chunk.organization_id == 10
    assert chunk.complex_id == 20
    assert chunk.filename == "manual.pdf"
    assert chunk.page_number == 1


def test_empty_index(embedding_model):
    results = search_similar_chunks(
        query="펌프는 어떻게 점검하나요?",
        indexed_chunks=[],
        embedding_model=embedding_model,
    )

    assert results == []


def test_invalid_top_k(embedding_model):
    with pytest.raises(ValueError):
        search_similar_chunks(
            query="펌프는 어떻게 점검하나요?",
            indexed_chunks=[],
            embedding_model=embedding_model,
            top_k=0,
        )


def test_invalid_vector_dimensions():
    with pytest.raises(ValueError):
        cosine_similarity(
            [1.0, 0.0],
            [1.0, 0.0, 0.0],
        )


def test_zero_vector_rejected():
    with pytest.raises(ValueError):
        cosine_similarity(
            [0.0, 0.0],
            [1.0, 0.0],
        )


def test_unknown_mock_text(embedding_model):
    with pytest.raises(
        ValueError,
        match="No mock embedding configured",
    ):
        embedding_model.embed_query("등록되지 않은 문장")


@pytest.mark.parametrize(
    "embedding",
    [
        [],
        [0.0, 0.0, 0.0],
        [float("nan"), 0.0, 1.0],
        [float("inf"), 0.0, 1.0],
    ],
)
def test_invalid_embedding(embedding):
    with pytest.raises(ValueError):
        serialize_vector(embedding)
