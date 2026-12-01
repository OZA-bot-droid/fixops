import pytest

from app.rag.openai_embedding import OpenAIEmbeddingModel


class FakeOpenAIClient:
    def __init__(
        self,
        *,
        dimensions: int = 1536,
    ):
        self.dimensions = dimensions

    def embed_query(self, text: str):
        return [1.0] + [0.0] * (
            self.dimensions - 1
        )

    def embed_documents(self, texts: list[str]):
        return [
            [1.0] + [0.0] * (
                self.dimensions - 1
            )
            for _ in texts
        ]


def make_model(dimensions=1536):
    return OpenAIEmbeddingModel(
        client=FakeOpenAIClient(
            dimensions=dimensions
        ),
        dimensions=1536,
    )


def test_embed_query_returns_1536_dimensions():
    model = make_model()

    result = model.embed_query("급수 펌프 점검")

    assert len(result) == 1536
    assert result[0] == 1.0


def test_embed_documents_returns_correct_count():
    model = make_model()

    results = model.embed_documents(
        [
            "급수 펌프 매뉴얼",
            "모터 점검 절차",
        ]
    )

    assert len(results) == 2
    assert all(
        len(vector) == 1536
        for vector in results
    )


def test_invalid_dimensions_raise_error():
    model = make_model(dimensions=3)

    with pytest.raises(
        ValueError,
        match="Unexpected embedding dimensions",
    ):
        model.embed_query("테스트")


def test_empty_query_is_rejected():
    model = make_model()

    with pytest.raises(
        ValueError,
        match="Query must not be empty",
    ):
        model.embed_query("   ")


def test_empty_documents_return_empty_list():
    model = make_model()

    assert model.embed_documents([]) == []


def test_zero_vector_is_rejected():
    class ZeroVectorClient(FakeOpenAIClient):
        def embed_query(self, text):
            return [0.0] * 1536

    model = OpenAIEmbeddingModel(
        client=ZeroVectorClient(),
        dimensions=1536,
    )

    with pytest.raises(
        ValueError,
        match="Zero embedding",
    ):
        model.embed_query("테스트")
