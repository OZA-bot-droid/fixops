from unittest.mock import Mock

import httpx
import pytest

from app.clients.workorder_client import (
    WorkOrderClientError,
    WorkOrderRestClient,
)


REQUEST_ARGS = {
    "bearer": "Bearer test-token",
    "organization_id": 1,
    "complex_id": 3,
    "query": "소화펌프",
    "page": 0,
    "size": 10,
}


def success_payload(content=None):

    if content is None:

        content = [
            {
                "id": 27,
                "organizationId": 1,
                "complexId": 3,
                "title": "소화펌프 고장",
                "status": "IN_PROGRESS",
                "assignedTo": 5,
                "estimatedDurationMinutes": 60,
            }
        ]

    return {
        "success": True,
        "timestamp": "2026-12-08T06:00:00Z",
        "data": {
            "content": content,
            "number": 0,
            "size": 10,
            "totalElements": len(content),
            "totalPages": 1 if content else 0,
        },
    }


@pytest.mark.asyncio
async def test_search_work_orders_success():

    def handler(request):

        assert request.method == "GET"
        assert request.url.path == "/work-orders"

        assert request.url.params["organizationId"] == "1"
        assert request.url.params["complexId"] == "3"
        assert request.url.params["title"] == "소화펌프"
        assert request.url.params["page"] == "0"
        assert request.url.params["size"] == "10"

        assert (
            request.headers["Authorization"]
            == "Bearer test-token"
        )

        return httpx.Response(
            200,
            json=success_payload(),
        )

    transport = httpx.MockTransport(handler)

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=transport,
    ) as client:

        workorder_client = WorkOrderRestClient(
            client,
        )

        result = await workorder_client.search_work_orders(
            **REQUEST_ARGS,
        )

    assert len(result.page.content) == 1
    assert result.page.content[0].id == 27
    assert result.page.content[0].title == "소화펌프 고장"


@pytest.mark.asyncio
async def test_search_technician_work_orders():

    paths = []

    def handler(request):

        paths.append(request.url.path)

        if request.url.path == "/work-orders":

            return httpx.Response(403)

        assert request.url.path == "/work-orders/my"

        assert (
            request.headers["Authorization"]
            == "Bearer test-token"
        )

        return httpx.Response(
            200,
            json=success_payload(),
        )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=httpx.MockTransport(handler),
    ) as client:

        result = await WorkOrderRestClient(
            client,
        ).search_work_orders(
            **REQUEST_ARGS,
        )

    assert result.page.content[0].id == 27

    assert paths == [
        "/work-orders",
        "/work-orders/my",
    ]


@pytest.mark.asyncio
async def test_search_empty_work_orders():

    transport = httpx.MockTransport(
        lambda request: httpx.Response(
            200,
            json=success_payload([]),
        )
    )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=transport,
    ) as client:

        result = await WorkOrderRestClient(
            client,
        ).search_work_orders(
            **REQUEST_ARGS,
        )

    assert result.page.content == []
    assert result.page.totalElements == 0


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "status,code,retryable",
    [
        (400, "INVALID_INPUT", False),
        (401, "UNAUTHENTICATED", False),
        (403, "ORG_ACCESS_DENIED", False),
        (404, "RESOURCE_NOT_FOUND", False),
        (429, "RATE_LIMITED", True),
        (503, "DEPENDENCY_UNAVAILABLE", True),
    ],
)
async def test_workorder_error_mapping(
    status,
    code,
    retryable,
):

    handler = Mock(
        return_value=httpx.Response(status),
    )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=httpx.MockTransport(handler),
    ) as client:

        with pytest.raises(
            WorkOrderClientError,
        ) as exc:

            await WorkOrderRestClient(
                client,
            ).search_work_orders(
                **REQUEST_ARGS,
            )

    assert exc.value.code == code
    assert exc.value.retryable is retryable

    assert handler.call_count == (
        2 if status == 403 else 1
    )


@pytest.mark.asyncio
async def test_invalid_workorder_response():

    transport = httpx.MockTransport(
        lambda request: httpx.Response(
            200,
            json={
                "success": True,
                "data": {},
            },
        )
    )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=transport,
    ) as client:

        with pytest.raises(
            WorkOrderClientError,
        ) as exc:

            await WorkOrderRestClient(
                client,
            ).search_work_orders(
                **REQUEST_ARGS,
            )

    assert exc.value.code == "DEPENDENCY_UNAVAILABLE"
    assert exc.value.retryable is False


@pytest.mark.asyncio
async def test_workorder_scope_mismatch():

    payload = success_payload()

    payload["data"]["content"][0]["organizationId"] = 999

    transport = httpx.MockTransport(
        lambda request: httpx.Response(
            200,
            json=payload,
        )
    )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=transport,
    ) as client:

        with pytest.raises(
            WorkOrderClientError,
        ) as exc:

            await WorkOrderRestClient(
                client,
            ).search_work_orders(
                **REQUEST_ARGS,
            )

    assert exc.value.code == "DEPENDENCY_UNAVAILABLE"


@pytest.mark.asyncio
async def test_workorder_connection_failure():

    def handler(request):

        raise httpx.ConnectError(
            "Connection failed",
            request=request,
        )

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=httpx.MockTransport(handler),
    ) as client:

        with pytest.raises(
            WorkOrderClientError,
        ) as exc:

            await WorkOrderRestClient(
                client,
            ).search_work_orders(
                **REQUEST_ARGS,
            )

    assert exc.value.code == "DEPENDENCY_UNAVAILABLE"
    assert exc.value.retryable is True


@pytest.mark.asyncio
async def test_search_invalid_size():

    handler = Mock()

    args = {
        **REQUEST_ARGS,
        "size": 21,
    }

    async with httpx.AsyncClient(
        base_url="http://workorder:8083",
        transport=httpx.MockTransport(handler),
    ) as client:

        with pytest.raises(
            WorkOrderClientError,
        ) as exc:

            await WorkOrderRestClient(
                client,
            ).search_work_orders(
                **args,
            )

    assert exc.value.code == "INVALID_INPUT"

    handler.assert_not_called()