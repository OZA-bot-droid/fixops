import math

from langchain_openai import OpenAIEmbeddings
from openai import (
    APIConnectionError,
    APITimeoutError,
    InternalServerError,
    RateLimitError,
)

from app.core.exceptions import AIProviderUnavailableError
from app.core.config import get_settings
from app.integrations.privacy import minimize_text


class OpenAIEmbeddingModel:
    def __init__(
        self,
        *,
        client: OpenAIEmbeddings,
        dimensions: int,
    ) -> None:

        if dimensions <= 0:
            raise ValueError("Embedding dimensions must be positive")

        self.client = client
        self.dimensions = dimensions

    @property
    def model_name(self) -> str:
        return self.client.model

    def _validate(
        self,
        vector: list[float],
    ) -> list[float]:

        if len(vector) != self.dimensions:
            raise ValueError("Unexpected embedding dimensions")

        if not all(
            math.isfinite(value)
            for value in vector
        ):
            raise ValueError("Embedding contains invalid values")

        if not any(value != 0 for value in vector):
            raise ValueError("Zero embedding is not supported")

        return vector

    def embed_query(
            self,
            text: str,
    ) -> list[float]:
        if not text.strip():
            raise ValueError("Query must not be empty")

        try:
            vector = self.client.embed_query(minimize_text(text))
        except (
                APIConnectionError,
                APITimeoutError,
                InternalServerError,
                RateLimitError,
        ) as exc:
            raise AIProviderUnavailableError(
                "Embedding provider unavailable"
            ) from exc

        return self._validate(vector)

    def embed_documents(
        self,
        texts: list[str],
    ) -> list[list[float]]:
        if not texts:
            return []

        if any(not text.strip() for text in texts):
            raise ValueError(
                "Document text must not be empty"
            )

        try:
            vectors = self.client.embed_documents([minimize_text(text) for text in texts])
        except (
                APIConnectionError,
                APITimeoutError,
                InternalServerError,
                RateLimitError,
        ) as exc:
            raise AIProviderUnavailableError("Embedding provider unavailable") from exc

        if len(vectors) != len(texts):
            raise ValueError("Embedding count mismatch")

        return [
            self._validate(vector)
            for vector in vectors
        ]


def get_embedding_model() -> OpenAIEmbeddingModel:
    settings = get_settings()

    client = OpenAIEmbeddings(
        model=settings.embedding_model,
        dimensions=settings.embedding_dimensions,
        api_key=settings.openai_api_key,
        request_timeout=settings.embedding_timeout_seconds,
        max_retries=settings.embedding_max_retries,
    )

    return OpenAIEmbeddingModel(
        client=client,
        dimensions=settings.embedding_dimensions,
    )
