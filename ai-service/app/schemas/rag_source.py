"""Shared source metadata for AI conversation responses."""

from pydantic import BaseModel, Field


class RagSource(BaseModel):
    document_id: int = Field(gt=0)
    filename: str = Field(min_length=1)
    page_number: int = Field(gt=0)
