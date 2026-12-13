"""REST contract tests; MockTransport never touches a real DB."""
import unittest

import httpx
from pydantic import ValidationError

from app.clients.workorder_read_client import ReadError, WorkOrderReadClient
from app.core.delegation import DelegatedContext
from app.schemas.workorder_read import (
    AdminWorkOrderFilters,
    ReportFilters,
    WorkOrderFilters,
)

NOW = "2026-12-12T05:00:00Z"


def record(**changes):
    return {
        "id": 27, "organizationId": 1, "complexId": 3, "locationId": 187,
        "title": "펌프 고장", "status": "REPORTED", "createdAt": NOW, "updatedAt": NOW,
        "assetId": 10, "priority": "HIGH", "reportedBy": 4, "assignedTo": 5,
        "description": "private text", "reportedByName": "신고자", "reviewedByName": "검토자", "assignedToName": "기술자",
        "bookingSummary": {"secret": True}, "workOrderId": 30, **changes,
    }


def page(*rows, number=0, size=10, total=None):
    count = len(rows) if total is None else total
    return {"content": list(rows), "number": number, "size": size,
            "totalElements": count, "totalPages": (count + size - 1) // size}


def response(data):
    return httpx.Response(200, json={"success": True, "data": data, "timestamp": NOW})


class RestReadTests(unittest.IsolatedAsyncioTestCase):
    def client(self, handler, complex_id=3):
        http = httpx.AsyncClient(base_url="http://workorder:8083",
                                 transport=httpx.MockTransport(handler),
                                 follow_redirects=False, trust_env=False)
        self.addAsyncCleanup(http.aclose)
        return WorkOrderReadClient(http, DelegatedContext("test-token", 1, complex_id))

    def check_request(self, request, path):
        self.assertEqual(request.method, "GET")
        self.assertEqual(request.url.path, path)
        self.assertEqual(request.headers["authorization"], "Bearer test-token")
        self.assertNotIn("x-fixops-mcp-key", request.headers)
        self.assertNotIn("x-member-id", request.headers)

    async def test_all_list_paths(self):
        for name, path, filters in (
            ("list_reports", "/work-orders/report", ReportFilters(locationId=187, title=" 펌프 ")),
            ("list_my_reports", "/work-orders/report/my", ReportFilters(locationId=187, title=" 펌프 ")),
            ("list_work_orders", "/work-orders", AdminWorkOrderFilters(locationId=187, assignedTo=5)),
            ("list_my_work_orders", "/work-orders/my", WorkOrderFilters(locationId=187, assetId=10)),
        ):
            with self.subTest(name=name):
                def handler(request):
                    self.check_request(request, path)
                    self.assertEqual(dict(request.url.params), {
                        "organizationId": "1", "complexId": "3", "page": "0", "size": "10",
                        **{k: str(v) for k, v in filters.params().items()},
                    })
                    return response(page(record()))
                result = await getattr(self.client(handler), name)(filters)
                self.assertEqual(result["count"], 1)
                self.assertEqual(result["items"][0]["reportedByName"], "신고자")
                if "report" in name:
                    self.assertEqual(result["items"][0]["reviewedByName"], "검토자")
                    self.assertNotIn("assignedToName", result["items"][0])
                else:
                    self.assertEqual(result["items"][0]["assignedToName"], "기술자")
                    self.assertNotIn("reviewedByName", result["items"][0])
                for private in ("reportedBy", "description", "bookingSummary", "assignedTo"):
                    self.assertNotIn(private, result["items"][0])

    async def test_details(self):
        for name, path in (("get_report", "/work-orders/report/27"),
                           ("get_my_report", "/work-orders/report/my/27")):
            with self.subTest(name=name):
                def handler(request):
                    self.check_request(request, path)
                    return response(record())
                result = await getattr(self.client(handler), name)(27)
                self.assertEqual(result["workOrderId"], 30)
                self.assertEqual(result["reportedByName"], "신고자")
                self.assertEqual(result["reviewedByName"], "검토자")
                self.assertNotIn("description", result)

    async def test_name_optional_and_invalid(self):
        result = await self.client(lambda _: response(record(reportedByName=None, reviewedByName=None))).get_report(27)
        self.assertIsNone(result["reportedByName"])
        self.assertIsNone(result["reviewedByName"])
        for invalid in (123, {"name": "not a string"}, "x" * 201):
            with self.subTest(invalid=invalid), self.assertRaises(ReadError):
                await self.client(lambda _: response(record(reportedByName=invalid))).get_report(27)

    async def test_pagination(self):
        for number, rows, total in [(1, [record()], 3), (2, [], 3), (0, [record(), record(id=28)], 3)]:
            with self.subTest(number=number):
                client = self.client(lambda _: response(page(*rows, number=number, size=2, total=total)))
                data = await client.list_reports(ReportFilters(page=number, size=2))
                self.assertEqual(data["page"], number)
                self.assertEqual(data["totalElements"], total)
                self.assertEqual(data["truncated"], number == 0)

    async def test_organization_without_complex(self):
        def handler(request):
            self.assertNotIn("complexId", request.url.params)
            return response(page(record(complexId=None)))
        result = await self.client(handler, None).list_reports(ReportFilters())
        self.assertIsNone(result["items"][0]["complexId"])

    async def test_scope_and_resource_mismatch(self):
        for changes in ({"organizationId": 2}, {"complexId": None}, {"complexId": True}, {"id": 28}, {"id": True},
                        {"status": "INVALID"}, {"createdAt": "2026-12-12T05:00:00"}):
            with self.subTest(changes=changes):
                with self.assertRaises(ReadError):
                    await self.client(lambda _: response(record(**changes))).get_report(27)

    async def test_invalid_pages(self):
        for data in (page(record(), record()), page(record(), number=1),
                     page(record(), total=10), {**page(record()), "totalPages": 99},
                     page(record(complexId=4)), page(record(status="COMPLETED"))):
            with self.subTest(data=data):
                with self.assertRaises(ReadError):
                    await self.client(lambda _: response(data)).list_reports(ReportFilters(status="REPORTED"))

    async def test_owner_consistency(self):
        for rows in ((record(reportedBy=None),),
                     (record(), record(id=28, reportedBy=6))):
            with self.subTest(rows=rows):
                with self.assertRaises(ReadError):
                    await self.client(lambda _: response(page(*rows))).list_my_reports(ReportFilters())

    async def test_error_codes_and_no_fallback(self):
        for status, code, retryable in ((400,"INVALID_INPUT",False), (401,"UNAUTHENTICATED",False),
                (403,"ORG_ACCESS_DENIED",False), (404,"RESOURCE_NOT_FOUND",False),
                (429,"RATE_LIMITED",True), (503,"DEPENDENCY_UNAVAILABLE",True),
                (302,"DEPENDENCY_UNAVAILABLE",False)):
            calls = []
            def handler(request):
                calls.append(request.url.path)
                return httpx.Response(status, headers={"location": "http://other.example"}, text="secret")
            with self.subTest(status=status), self.assertRaises(ReadError) as cm:
                await self.client(handler).list_reports(ReportFilters())
            self.assertEqual((cm.exception.code, cm.exception.retryable), (code, retryable))
            self.assertEqual(calls, ["/work-orders/report"])

    async def test_bad_envelope(self):
        for payload in ([], {"success": False, "data": record()}, {"success": True}, {"success": 1, "data": record()}):
            with self.subTest(payload=payload), self.assertRaises(ReadError):
                await self.client(lambda _: httpx.Response(200, json=payload)).get_report(27)

    async def test_connection_error(self):
        def handler(request):
            raise httpx.ConnectError("secret", request=request)
        with self.assertRaises(ReadError) as cm:
            await self.client(handler).get_report(27)
        self.assertTrue(cm.exception.retryable)

    async def test_histories(self):
        for name, suffix, fields in (
            ("get_work_order_status_history", "history", {"fromStatus": None, "toStatus": "REPORTED"}),
            ("get_work_order_assignment_history", "assignment-history", {"fromTechnicianId": None, "toTechnicianId": 5, "fromTechnicianName": None, "toTechnicianName": "기술자"}),
        ):
            calls = []
            def handler(request):
                calls.append(request.url.path)
                if request.url.path.endswith(suffix):
                    return response([{"id": i, "workOrderId": 27, "createdAt": NOW, "changedBy": 7, "changedByName": "변경자", **fields}
                                     for i in (1, 2)])
                return response(record())
            result = await getattr(self.client(handler), name)(27, 1)
            self.assertEqual(calls, ["/work-orders/27", f"/work-orders/27/{suffix}", "/work-orders/27"])
            self.assertEqual(result["items"][0]["id"], 2)
            self.assertTrue(result["truncated"])
            self.assertNotIn("changedBy", result["items"][0])
            self.assertEqual(result["items"][0]["changedByName"], "변경자")
            if suffix == "assignment-history":
                self.assertIsNone(result["items"][0]["fromTechnicianName"])
                self.assertEqual(result["items"][0]["toTechnicianName"], "기술자")

    async def test_history_wrong_scope_or_id(self):
        for parent, history_id in ((record(organizationId=2), 27), (record(), 28)):
            calls = []
            def handler(request):
                calls.append(request.url.path)
                if request.url.path.endswith("/history"):
                    return response([{"id": 1, "workOrderId": history_id, "fromStatus": None,
                                      "toStatus": "REPORTED", "createdAt": NOW}])
                return response(parent)
            with self.assertRaises(ReadError):
                await self.client(handler).get_work_order_status_history(27)
            self.assertEqual(len(calls), 1 if parent["organizationId"] == 2 else 2)

    async def test_history_recheck_deny(self):
        calls = []
        def handler(request):
            calls.append(request.url.path)
            if len(calls) == 3:
                return httpx.Response(403)
            return response([] if request.url.path.endswith("/history") else record())
        with self.assertRaises(ReadError) as cm:
            await self.client(handler).get_work_order_status_history(27)
        self.assertEqual(cm.exception.code, "ORG_ACCESS_DENIED")

    async def test_assignment_history_403_no_fallback(self):
        def handler(request):
            return httpx.Response(403) if request.url.path.endswith("/assignment-history") else response(record())
        with self.assertRaises(ReadError) as cm:
            await self.client(handler).get_work_order_assignment_history(27)
        self.assertEqual(cm.exception.code, "ORG_ACCESS_DENIED")

    async def test_limit_and_input_validation(self):
        def unexpected(_):
            self.fail("must not send invalid request")
        client = self.client(unexpected)
        for invalid in (0, -1, True, "27", 2**63):
            with self.assertRaises(ReadError):
                await client.get_report(invalid)
        for invalid in (0, 51, True):
            with self.assertRaises(ReadError):
                await client.get_work_order_status_history(27, invalid)
        for changes in ({"organizationId": 1}, {"size": 21}, {"page": True}, {"status": "BAD"}, {"locationId": -1}):
            with self.assertRaises(ValidationError):
                ReportFilters(**changes)
        with self.assertRaises(ValidationError):
            WorkOrderFilters(assignedTo=5)

    async def test_response_size_limit(self):
        with self.assertRaises(ReadError):
            await self.client(lambda _: httpx.Response(200, content=b"x" * (2 * 1024 * 1024 + 1))).get_report(27)
