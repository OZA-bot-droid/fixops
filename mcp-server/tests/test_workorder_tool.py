
import json
from types import SimpleNamespace
from unittest.mock import Mock

import httpx
import pytest
from mcp.server.mcpserver.exceptions import ToolError

from app.core.config import get_settings
from app.tools import workorder

SERVICE_KEY = "k" * 43


# 등록된 MCP Tool을 단위 테스트에서 호출하기 위한 클래스
class ToolRegistry:

    def __init__(self):
        self.tools = {}

    def tool(self):

        def add(fn):
            self.tools[fn.__name__] = fn
            return fn

        return add


# 테스트 환경 설정
@pytest.fixture(autouse=True)
def reset_settings_cache(monkeypatch):

    monkeypatch.setenv(
        "MCP_SERVICE_KEY",
        SERVICE_KEY,
    )

    get_settings.cache_clear()

    yield

    get_settings.cache_clear()


# 인증 컨텍스트 생성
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


# WorkOrder REST API 정상 응답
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
                    "locationId": 187,
                    "assetId": 10,
                    "title": "소화펌프 고장",
                    "status": "IN_PROGRESS",
                    "priority": "HIGH",
                    "assignedTo": 5,
                    "assignedToName": "담당 기술자",
                    "reportedByName": "등록자",
                    "estimatedDurationMinutes": 60,
                    "createdAt": "2026-12-08T05:00:00Z",
                    "updatedAt": "2026-12-08T06:00:00Z",
                }
            ],
            "number": 0,
            "size": 10,
            "totalElements": 1,
            "totalPages": 1,
        },
    }


# 실제 Adapter의 HTTP 통신을 Mock으로 대체
def install_mock_client(
    monkeypatch,
    handler,
):

    adapter = workorder.WorkOrderRestAdapter(
        base_url="http://workorder:8083",
        transport=httpx.MockTransport(handler),
    )

    monkeypatch.setattr(
        workorder,
        "WorkOrderRestAdapter",
        lambda: adapter,
    )

    registry = ToolRegistry()

    workorder.register(registry)

    return registry.tools["search_work_orders"]


# 1. 작업지시 검색 성공
@pytest.mark.asyncio
async def test_search_work_orders_success(
    monkeypatch,
):

    monkeypatch.setenv("WORKORDER_RESOURCE_LABELS_ENABLED", "false")

    requests = []

    def handler(request):

        requests.append(request)

        assert request.method == "GET"
        assert request.url.path == "/work-orders"

        assert request.url.params["organizationId"] == "1"
        assert request.url.params["complexId"] == "3"
        assert request.url.params["title"] == "소화펌프"
        assert request.url.params["page"] == "0"
        assert request.url.params["size"] == "10"

        assert request.headers["Authorization"] == (
            "Bearer test-token"
        )

        assert "X-FixOps-MCP-Key" not in request.headers

        return httpx.Response(
            200,
            json=success_response(),
        )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    result = await search_work_orders(
        title="소화펌프",
        ctx=make_context(),
    )

    assert result["ok"] is True
    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]
    assert result["data"]["count"] == 1
    assert result["data"]["truncated"] is False

    item = result["data"]["items"][0]

    assert item == {
        "id": 27,
        "organizationId": 1,
        "complexId": 3,
        "locationId": 187,
        "assetId": 10,
        "assignedToName": "담당 기술자",
        "reportedByName": "등록자",
        "title": "소화펌프 고장",
        "status": "IN_PROGRESS",
        "priority": "HIGH",
        "createdAt": "2026-12-08T05:00:00Z",
        "updatedAt": "2026-12-08T06:00:00Z",
    }

    # 내부 정보 노출 방지 검증
    assert "assignedTo" not in item
    assert "estimatedDurationMinutes" not in item

    assert result["meta"]["sourceService"] == "workorder"
    assert result["meta"]["resourceIds"] == ["27"]
    assert result["meta"]["visibility"] == "complex"
    assert result["meta"]["checkedAt"]

    assert len(requests) == 1


# 2. 검색어 없는 작업지시 목록 조회
@pytest.mark.asyncio
async def test_search_work_orders_without_query(
    monkeypatch,
):

    requests = []

    def handler(request):

        requests.append(request)

        assert request.url.path == "/work-orders"
        assert "title" not in request.url.params

        assert request.url.params["organizationId"] == "1"
        assert request.url.params["complexId"] == "3"

        return httpx.Response(
            200,
            json=success_response(),
        )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    result = await search_work_orders(
        ctx=make_context(),
    )

    assert result["ok"] is True
    assert result["data"]["count"] == 1
    assert result["data"]["truncated"] is False

    assert len(requests) == 1


# 3. 잘못된 MCP 서비스 키 차단
@pytest.mark.asyncio
async def test_invalid_service_key(
    monkeypatch,
):

    handler = Mock(
        side_effect=AssertionError(
            "Invalid service key must not send HTTP requests"
        )
    )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    with pytest.raises(ToolError) as exc:
        await search_work_orders(
            title="소화펌프",
            ctx=make_context(key="invalid"),
        )
    result = json.loads(str(exc.value))
    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]

    assert result["ok"] is False

    assert result["error"] == {
        "code": "UNAUTHENTICATED",
        "retryable": False,
    }

    handler.assert_not_called()


# 4. 잘못된 조직 ID 차단
@pytest.mark.asyncio
async def test_invalid_organization(
    monkeypatch,
):

    handler = Mock(
        side_effect=AssertionError(
            "Invalid organization must not send HTTP requests"
        )
    )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    with pytest.raises(ToolError) as exc:
        await search_work_orders(
            ctx=make_context(
                organization_id="-1",
            ),
        )
    result = json.loads(str(exc.value))
    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]

    assert result["ok"] is False

    assert result["error"] == {
        "code": "UNAUTHENTICATED",
        "retryable": False,
    }

    handler.assert_not_called()


# 5. WorkOrder 서비스 접근 권한 오류
@pytest.mark.asyncio
async def test_workorder_access_denied(
    monkeypatch,
):

    handler = Mock(
        return_value=httpx.Response(403),
    )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    with pytest.raises(ToolError) as exc:
        await search_work_orders(
            ctx=make_context(),
        )
    result = json.loads(str(exc.value))
    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]

    assert result["ok"] is False

    assert result["error"] == {
        "code": "ORG_ACCESS_DENIED",
        "retryable": False,
    }

    # 권한 실패 시 다른 경로로 재호출하지 않음
    handler.assert_called_once()

    request = handler.call_args.args[0]

    assert request.url.path == "/work-orders"


# 6. WorkOrder 서비스 장애 처리
@pytest.mark.asyncio
async def test_workorder_dependency_unavailable(
    monkeypatch,
):

    handler = Mock(
        return_value=httpx.Response(503),
    )

    search_work_orders = install_mock_client(
        monkeypatch,
        handler,
    )

    with pytest.raises(ToolError) as exc:
        await search_work_orders(
            ctx=make_context(),
        )
    result = json.loads(str(exc.value))
    assert result["toolName"] == "search_work_orders"
    assert result["traceId"]

    assert result["ok"] is False

    assert result["error"] == {
        "code": "DEPENDENCY_UNAVAILABLE",
        "retryable": True,
    }

    handler.assert_called_once()
