from types import SimpleNamespace
from unittest.mock import Mock

import httpx
import pytest

from app.core.config import get_settings
from app.tools import workorder


SERVICE_KEY = "k" * 43


@pytest.fixture(autouse=True)
def reset_settings_cache(monkeypatch):

    monkeypatch.setenv(
        "MCP_SERVICE_KEY",
        SERVICE_KEY,
    )

    get_settings.cache_clear()

    yield

    get_settings.cache_clear()


def make_context(
    *,
    key=SERVICE_KEY,
    organization_id="1",
    complex_id="3",
):

    return SimpleNamespace(
        headers={
            "x-fixops-mcp-key": key,
            "authorization": "Bearer test-token",
            "x-organization-id": organization_id,
            "x-complex-id": complex_id,
        },
    )


def success_response():

    return {
        "success": True,
        "timestamp": "2026-12-08T06:00:00Z",
        "data": {
            "content": [
                {
                    "id": 27,
                    "organizationId": 1,
                    "complexId": 3,
                    "title": "소화펌프 고장",
                    "status": "IN_PROGRESS",
                    "assignedTo": 5,
                    "estimatedDurationMinutes": 60,
                }
            ],
            "number": 0,
            "size": 10,
            "totalElements": 1,
            "totalPages": 1,
        },
    }


def install_mock_client(
    monkeypatch,
    handler,
):

    def create_client():

        return httpx.AsyncClient(
            base_url="http://workorder:8083",
            transport=httpx.MockTransport(handler),
        )

    monkeypatch.setattr(
        workorder,
        "create_workorder_http_client",
        create_client,
    )


@pytest.mark.asyncio
async def test_search_work_orders_success(
    monkeypatch,
):

    def handler(request):

        assert request.url.params["organizationId"] == "1"
        assert request.url.params["complexId"] == "3"
        assert request.url.params["title"] == "소화펌프"

        return httpx.Response(
            200,
            json=success_response(),
        )

    install_mock_client(
        monkeypatch,
        handler,
    )

    result = await workorder.search_work_orders(
        query="소화펌프",
        ctx=make_context(),
    )

    assert result["ok"] is True

    assert result["data"]["count"] == 1

    assert result["data"]["items"][0] == {
        "workOrderId": 27,
        "title": "소화펌프 고장",
        "status": "IN_PROGRESS",
        "estimatedDurationMinutes": 60,
        "assignedTo": 5,
    }

    assert (
        result["meta"]["sourceService"]
        == "workorder"
    )

    assert (
        result["meta"]["resourceId"]
        == "workorder:list"
    )

    assert result["data"]["hasNext"] is False


@pytest.mark.asyncio
async def test_search_work_orders_without_query(
    monkeypatch,
):

    def handler(request):

        assert "title" not in request.url.params

        return httpx.Response(
            200,
            json=success_response(),
        )

    install_mock_client(
        monkeypatch,
        handler,
    )

    result = await workorder.search_work_orders(
        ctx=make_context(),
    )

    assert result["ok"] is True


@pytest.mark.asyncio
async def test_invalid_service_key(
    monkeypatch,
):

    factory = Mock()

    monkeypatch.setattr(
        workorder,
        "create_workorder_http_client",
        factory,
    )

    result = await workorder.search_work_orders(
        query="소화펌프",
        ctx=make_context(key="invalid"),
    )

    assert result["ok"] is False

    assert (
        result["error"]["code"]
        == "UNAUTHENTICATED"
    )

    factory.assert_not_called()


@pytest.mark.asyncio
async def test_invalid_organization(
    monkeypatch,
):

    factory = Mock()

    monkeypatch.setattr(
        workorder,
        "create_workorder_http_client",
        factory,
    )

    result = await workorder.search_work_orders(
        ctx=make_context(
            organization_id="-1",
        ),
    )

    assert result["ok"] is False
    assert result["error"]["code"] == "UNAUTHENTICATED"

    factory.assert_not_called()


@pytest.mark.asyncio
async def test_workorder_access_denied(
    monkeypatch,
):

    install_mock_client(
        monkeypatch,
        lambda request: httpx.Response(403),
    )

    result = await workorder.search_work_orders(
        ctx=make_context(),
    )

    assert result["ok"] is False

    assert result["error"] == {
        "code": "ORG_ACCESS_DENIED",
        "retryable": False,
    }

    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]


@pytest.mark.asyncio
async def test_workorder_dependency_unavailable(
    monkeypatch,
):

    install_mock_client(
        monkeypatch,
        lambda request: httpx.Response(503),
    )

    result = await workorder.search_work_orders(
        ctx=make_context(),
    )

    assert result["ok"] is False

    assert result["error"] == {
        "code": "DEPENDENCY_UNAVAILABLE",
        "retryable": True,
    }