import unittest
from types import SimpleNamespace

import httpx

from app.core.delegation import DelegatedContext
from app.core.workorder_resource_labels import enrich_resource_labels


class ResourceLabelsTests(unittest.IsolatedAsyncioTestCase):
    context = DelegatedContext("test-token", 1, 3)
    settings = SimpleNamespace(workorder_resource_labels_enabled=True,
                               asset_service_url="http://asset:8082",
                               asset_timeout_seconds=2.0)

    def data(self):
        return {"items": [{"id": 50, "organizationId": 1, "complexId": 3,
                           "locationId": 10, "assetId": 20}]}

    async def test_staff_labels(self):
        calls = []
        def handler(request):
            calls.append(request.url.path)
            self.assertEqual(request.headers["authorization"], "Bearer test-token")
            self.assertEqual(dict(request.url.params), {"organizationId": "1", "complexId": "3"})
            common = {"organizationId": 1, "complexId": 3}
            rows = ([dict(common, id=10, name="기계실")] if request.url.path == "/api/locations"
                    else [dict(common, id=20, locationId=10, name="펌프")])
            return httpx.Response(200, json=rows)
        result = await enrich_resource_labels(self.data(), self.context, self.settings,
                                              transport=httpx.MockTransport(handler))
        self.assertEqual(result["items"][0]["locationName"], "기계실")
        self.assertEqual(result["items"][0]["assetName"], "펌프")
        self.assertEqual(calls, ["/api/locations", "/api/assets"])

    async def test_household_exact_unit_only(self):
        def handler(request):
            if request.url.path == "/api/locations/household-unit":
                self.assertEqual(request.url.params["locationId"], "10")
                return httpx.Response(200, json={"id": 10, "organizationId": 1, "complexId": 3,
                                                 "locationType": "UNIT", "name": "103호"})
            return httpx.Response(403)
        result = await enrich_resource_labels(self.data(), self.context, self.settings,
                                              transport=httpx.MockTransport(handler))
        self.assertEqual(result["items"][0]["locationName"], "103호")
        self.assertIsNone(result["items"][0]["assetName"])

    async def test_wrong_scope_never_used(self):
        def handler(request):
            return httpx.Response(200, json=[{"id": 10, "organizationId": 2,
                                             "complexId": 3, "name": "다른 조직"}])
        result = await enrich_resource_labels(self.data(), self.context, self.settings,
                                              transport=httpx.MockTransport(handler))
        self.assertIsNone(result["items"][0]["locationName"])
        self.assertIsNone(result["items"][0]["assetName"])

    async def test_asset_location_mismatch(self):
        def handler(request):
            if request.url.path == "/api/locations":
                return httpx.Response(200, json=[])
            return httpx.Response(200, json=[{"id": 20, "organizationId": 1, "complexId": 3,
                                             "locationId": 999, "name": "다른 장소"}])
        result = await enrich_resource_labels(self.data(), self.context, self.settings,
                                              transport=httpx.MockTransport(handler))
        self.assertIsNone(result["items"][0]["assetName"])

    async def test_disabled_or_unauthorized_business_data_never_calls(self):
        def handler(_):
            self.fail("Unexpected downstream call")
        transport = httpx.MockTransport(handler)
        await enrich_resource_labels(self.data(), self.context,
                                     SimpleNamespace(workorder_resource_labels_enabled=False),
                                     transport=transport)
        await enrich_resource_labels({"items": [{"organizationId": 2, "complexId": 3, "locationId": 10}]},
                                     self.context, self.settings, transport=transport)
