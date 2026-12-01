import json

import pytest
from fastapi import HTTPException
from starlette.requests import Request

from app.api.exception_handlers import (
    ai_provider_exception_handler,
    http_exception_handler,
    unexpected_exception_handler,
)
from app.core.exceptions import AIProviderUnavailableError


def make_request():
    """예외 처리 함수에 전달할 가짜 HTTP 요청."""
    return Request(
        scope={
            "type": "http",
            "method": "POST",
            "path": "/ai/conversations/start",
            "headers": [],
        }
    )


def response_json(response):
    """JSONResponse의 응답 본문을 dict로 변환."""
    return json.loads(response.body)


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "status_code,expected_code",
    [
        (403, "ORG_ACCESS_DENIED"),
        (504, "DEPENDENCY_UNAVAILABLE"),
    ],
)
async def test_http_errors_use_safe_response(
    status_code,
    expected_code,
):
    """HTTP 오류의 코드와 응답 형식을 검증한다."""

    response = await http_exception_handler(
        make_request(),
        HTTPException(
            status_code=status_code,
            detail="Sensitive internal information",
        ),
    )

    data = response_json(response)

    assert response.status_code == status_code
    assert data["error"]["code"] == expected_code
    assert "Sensitive internal information" not in (
        data["error"]["message"]
    )
    assert response.headers["Cache-Control"] == "no-store"


@pytest.mark.asyncio
async def test_unexpected_error_hides_internal_details():
    """예상하지 못한 DB 오류의 내부 정보를 숨긴다."""

    secret = "postgresql://admin:secret@localhost/db"

    response = await unexpected_exception_handler(
        make_request(),
        RuntimeError(secret),
    )

    data = response_json(response)

    assert response.status_code == 500
    assert data["error"]["code"] == "INTERNAL_ERROR"
    assert secret not in response.body.decode("utf-8")
    assert data["traceId"]
    assert data["timestamp"]
    assert response.headers["Cache-Control"] == "no-store"


@pytest.mark.asyncio
async def test_llm_provider_error_returns_503():
    """LLM 서비스 장애는 503으로 변환한다."""

    response = await ai_provider_exception_handler(
        make_request(),
        AIProviderUnavailableError(
            "Provider API key or internal error"
        ),
    )

    data = response_json(response)

    assert response.status_code == 503
    assert data["error"]["code"] == "AI_PROVIDER_UNAVAILABLE"

    assert "API key" not in response.body.decode("utf-8")
