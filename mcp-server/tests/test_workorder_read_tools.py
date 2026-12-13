"""Tool registration, delegation, response envelopes and fail-closed behavior."""
import unittest
from types import SimpleNamespace
from unittest.mock import patch

import httpx
from mcp.server.mcpserver import MCPServer

from app.schemas.workorder_read import ReportFilters
from app.tools import workorder_read
from tests.test_workorder_read_client import NOW, page, record, response

KEY = "k" * 43
TOOLS = {
    "list_reports", "list_my_reports", "get_report", "get_my_report",
    "list_work_orders", "list_my_work_orders", "get_work_order_status_history",
    "get_work_order_assignment_history",
}


class Registry:
    def __init__(self):
        self.tools = {}

    def tool(self):
        def add(fn):
            if fn.__name__ in self.tools:
                raise AssertionError("duplicate tool")
            self.tools[fn.__name__] = fn
            return fn
        return add


class ReadToolTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.registry = Registry()
        workorder_read.register(self.registry)
        self.ctx = SimpleNamespace(headers={
            "x-fixops-mcp-key": KEY, "authorization": "Bearer test-token",
            "x-organization-id": "1", "x-complex-id": "3",
        })
        settings = SimpleNamespace(mcp_service_key=KEY, workorder_service_url="http://workorder:8083")
        mock = patch.object(workorder_read, "get_settings", return_value=settings)
        mock.start()
        self.addCleanup(mock.stop)

    def install_http(self, handler):
        mock = patch.object(workorder_read, "create_read_http_client", side_effect=lambda url:
            httpx.AsyncClient(base_url=url, transport=httpx.MockTransport(handler),
                              follow_redirects=False, trust_env=False))
        result = mock.start()
        self.addCleanup(mock.stop)
        return result

    def test_registration(self):
        self.assertEqual(set(self.registry.tools), TOOLS)
        # Also exercise the project's actual SDK registration, not just a mock.
        server = MCPServer("WorkOrder read registration test")
        workorder_read.register(server)

    async def test_lists(self):
        for name, path, resource_type in (
            ("list_reports", "/work-orders/report", "report"),
            ("list_my_reports", "/work-orders/report/my", "report"),
            ("list_work_orders", "/work-orders", "workOrder"),
            ("list_my_work_orders", "/work-orders/my", "workOrder"),
        ):
            with self.subTest(name=name):
                def handler(request):
                    self.assertEqual(request.url.path, path)
                    self.assertEqual(request.headers["authorization"], "Bearer test-token")
                    return response(page(record()))
                self.install_http(handler)
                result = await self.registry.tools[name](ctx=self.ctx)
                self.assertTrue(result["ok"])
                self.assertEqual(result["meta"]["resourceType"], resource_type)
                self.assertEqual(result["meta"]["resourceIds"], ["27"])

    async def test_details(self):
        for name, path in (("get_report", "/work-orders/report/27"),
                           ("get_my_report", "/work-orders/report/my/27")):
            with self.subTest(name=name):
                def handler(request):
                    self.assertEqual(request.url.path, path)
                    return response(record())
                self.install_http(handler)
                result = await self.registry.tools[name](27, ctx=self.ctx)
                self.assertTrue(result["ok"])
                self.assertEqual(result["meta"]["resourceId"], "27")
                self.assertEqual(result["meta"]["resourceType"], "report")

    async def test_history_metadata_identifies_parent(self):
        def handler(request):
            if request.url.path.endswith("/history"):
                return response([{"id": 99, "workOrderId": 27, "fromStatus": None,
                                  "toStatus": "REPORTED", "createdAt": NOW}])
            return response(record())
        self.install_http(handler)
        result = await self.registry.tools["get_work_order_status_history"](27, ctx=self.ctx)
        self.assertTrue(result["ok"])
        self.assertEqual(result["meta"]["resourceId"], "27")
        self.assertNotIn("resourceIds", result["meta"])

    async def test_invalid_delegation_never_opens_client(self):
        factory = self.install_http(lambda _: self.fail("HTTP called"))
        for key, value in (("x-fixops-mcp-key", "bad"), ("authorization", "bad"),
                           ("x-organization-id", "-1"), ("x-complex-id", "0")):
            ctx = SimpleNamespace(headers={**self.ctx.headers, key: value})
            result = await self.registry.tools["list_reports"](ctx=ctx)
            self.assertEqual(result["error"], {"code": "UNAUTHENTICATED", "retryable": False})
        factory.assert_not_called()

    async def test_forbidden_response(self):
        self.install_http(lambda _: httpx.Response(403, json={"error": {"message": "private"}}))
        result = await self.registry.tools["list_reports"](ctx=self.ctx, filters=ReportFilters())
        self.assertEqual(result, {"ok": False, "error": {"code": "ORG_ACCESS_DENIED", "retryable": False}})

    async def test_wrong_scope(self):
        self.install_http(lambda _: response(page(record(organizationId=2))))
        result = await self.registry.tools["list_reports"](ctx=self.ctx)
        self.assertFalse(result["ok"])
        self.assertNotIn("data", result)

    async def test_bad_id(self):
        self.install_http(lambda _: self.fail("HTTP called for invalid ID"))
        self.assertEqual((await self.registry.tools["get_report"](True, ctx=self.ctx))["error"]["code"], "INVALID_INPUT")
