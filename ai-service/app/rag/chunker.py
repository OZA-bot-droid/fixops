import re
from functools import lru_cache

import tiktoken

from app.rag.document_models import DocumentChunk, DocumentPage


@lru_cache(maxsize=8)
def _encoding(model_name: str):
    try:
        return tiktoken.encoding_for_model(model_name)
    except KeyError:
        return tiktoken.get_encoding("cl100k_base")


_BOUNDARIES = (
    re.compile(r"\n[ \t]*\n"),
    re.compile(r"[.!?。！？](?=\s|$)"),
    re.compile(r"\n"),
    re.compile(r"\s+"),
)


def split_document_page(
    page: DocumentPage,
    *,
    chunk_size: int = 800,
    chunk_overlap: int = 100,
    max_tokens: int = 512,
    model_name: str = "text-embedding-3-small",
) -> list[DocumentChunk]:
    if chunk_size <= 0 or max_tokens <= 0:
        raise ValueError("chunk_size and max_tokens must be positive")
    if chunk_overlap < 0 or chunk_overlap >= chunk_size:
        raise ValueError("chunk_overlap must be between 0 and chunk_size")

    text = page.text.strip()
    if not text:
        return []

    encoding = _encoding(model_name)
    chunks: list[DocumentChunk] = []
    start = 0

    def fits(value: str) -> bool:
        return len(encoding.encode(value, disallowed_special=())) <= max_tokens

    while start < len(text):
        end = min(start + chunk_size, len(text))
        # Reduce the character window until its actual token count fits.
        while not fits(text[start:end]):
            if end - start == 1:
                raise ValueError("Token budget cannot fit a single character")
            end = start + max(1, (end - start) // 2)

        if end < len(text):
            window = text[start:end]
            minimum = max(len(window) // 2, chunk_overlap + 1)
            for pattern in _BOUNDARIES:
                candidates = [
                    match.end() for match in pattern.finditer(window)
                    if match.end() >= minimum
                ]
                if candidates and fits(window[:candidates[-1]]):
                    end = start + candidates[-1]
                    break

        content = text[start:end].strip()
        if content:
            chunks.append(
                DocumentChunk(
                    document_id=page.document_id,
                    organization_id=page.organization_id,
                    complex_id=page.complex_id,
                    filename=page.filename,
                    page_number=page.page_number,
                    chunk_index=len(chunks),
                    content=content,
                )
            )
        if end == len(text):
            break

        # Limit overlap for short token-constrained windows; always advance.
        overlap = min(chunk_overlap, (end - start) // 2)
        start = end - overlap

    return chunks


def split_document(
    pages: list[DocumentPage],
    *,
    chunk_size: int = 800,
    chunk_overlap: int = 100,
    max_tokens: int = 512,
    model_name: str = "text-embedding-3-small",
) -> list[DocumentChunk]:
    return [
        chunk
        for page in pages
        for chunk in split_document_page(
            page,
            chunk_size=chunk_size,
            chunk_overlap=chunk_overlap,
            max_tokens=max_tokens,
            model_name=model_name,
        )
    ]
