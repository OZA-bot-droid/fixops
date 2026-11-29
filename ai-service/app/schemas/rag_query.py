from pydantic import BaseModel, Field


class RagQueryRequest(BaseModel):
    query: str = Field(min_length=1, max_length=4000)
    complex_id: int | None = Field(default=None, gt=0)
    top_k: int = Field(default=3, ge=1, le=10)
