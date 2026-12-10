from collections.abc import Sequence


class MockEmbedding:
    """테스트에서 미리 정의한 벡터를 반환하는 Embedding 모델."""

    model_name = "text-embedding-3-small"

    def __init__(
        self,
        vectors: dict[str, list[float]],
    ) -> None:
        if not vectors:
            raise ValueError("vectors must not be empty")

        self.vectors = vectors

    def embed_query(self, text: str) -> list[float]:
        if text not in self.vectors:
            raise ValueError(
                f"No mock embedding configured for: {text}"
            )

        return list(self.vectors[text])

    def embed_documents(
        self,
        texts: Sequence[str],
    ) -> list[list[float]]:
        return [
            self.embed_query(text)
            for text in texts
        ]