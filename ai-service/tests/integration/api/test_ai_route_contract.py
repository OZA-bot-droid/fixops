"""Guard the public AI API contract across FastAPI router implementations."""

from fastapi.testclient import TestClient

from app.main import app


def registered_operations() -> set[tuple[str, str]]:
    """OpenAPI includes routes nested by include_router() in newer FastAPI."""
    return {
        (method.upper(), path)
        for path, path_item in app.openapi()["paths"].items()
        for method in path_item
        if method.lower() in {
            "get", "post", "put", "patch", "delete", "head", "options", "trace"
        }
    }


def test_standalone_ai_routes_are_not_registered():
    registered = registered_operations()

    assert ("POST", "/ai/chat") not in registered
    assert ("POST", "/ai/rag/query") not in registered


def test_conversation_and_document_routes_remain_registered():
    registered = registered_operations()
    expected = {
        ("POST", "/ai/conversations/start"),
        ("POST", "/ai/conversations/{conversation_id}/messages"),
        ("GET", "/ai/conversations"),
        ("POST", "/ai/documents/upload"),
        ("GET", "/ai/documents"),
        ("DELETE", "/ai/documents/{document_id}/grants/{member_id}"),
    }

    assert expected <= registered, (
        f"Missing registered API operations: {sorted(expected - registered)}; "
        f"registered={sorted(registered)}"
    )


def test_conversation_start_is_reachable_but_requires_authentication():
    """An actual request distinguishes registered routes from OpenAPI only."""
    response = TestClient(app).post(
        "/ai/conversations/start",
        json={"message": "Pump check", "top_k": 3},
        headers={"Idempotency-Key": "8d21b6d9-7767-48ed-b5c6-472511a21f4e"},
    )

    assert response.status_code == 401
