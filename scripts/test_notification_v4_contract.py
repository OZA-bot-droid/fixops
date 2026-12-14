"""Validate candidate V4 contract; no broker or service activation."""
import copy
import json
import unittest
from pathlib import Path
from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parents[1]
EVENTS = ROOT / "contracts/events"
SCHEMA = json.loads((EVENTS / "notification-v4.schema.json").read_text())
REGISTRY = json.loads((EVENTS / "notification-v4.routes.json").read_text())
VALIDATOR = Draft202012Validator(SCHEMA, format_checker=FormatChecker())
SUBJECTS = {
    "ORGANIZATION_REQUESTED": {},
    "ORGANIZATION_APPROVED": {},
    "ORGANIZATION_REJECTED": {},

    "MEMBER_JOIN_DECIDED": {"applicantMemberId": "11", "decision": "APPROVED"},
    "ASSET_REGISTERED": {},
    "INVENTORY_REQUESTED": {"requesterMemberId": "11"},
    "INVENTORY_REQUEST_DECIDED": {"requesterMemberId": "11", "decision": "REJECTED"},
    "BOOKING_CONFIRMED": {"workOrderId": "12", "requesterMemberId": "11", "requesterOccupancyVersion": "3", "requesterHomeLocationId": "14"},
    "AI_DOCUMENT_INDEXED": {"requesterMemberId": "11"},
}

def fixture(route):
    lifecycle = route["eventType"].startswith("ORGANIZATION_")
    return dict(schemaVersion=4, eventId="12345678-1234-4234-8234-123456789abc",
                sourceService=route["sourceService"], eventType=route["eventType"],
                occurredAt="2026-12-10T00:00:00Z", organizationId="1", complexId=None if lifecycle else "2",
                locationId=None, resourceType=route["resourceType"], resourceId="1" if lifecycle else "9223372036854775807",
                operationId=None, actorMemberId="11", subject=copy.deepcopy(SUBJECTS[route["eventType"]]))

def valid_route(event, route):
    return VALIDATOR.is_valid(event) and any(
        all(event[k] == r[k] for k in ("eventType", "sourceService", "resourceType"))
        and route == r["routingKey"] for r in REGISTRY["routes"])

class ContractTest(unittest.TestCase):
    def test_schema_and_registry(self):
        Draft202012Validator.check_schema(SCHEMA)
        routes = REGISTRY["routes"]
        self.assertEqual(REGISTRY["status"], "candidate-only")
        self.assertEqual(set(SUBJECTS), {r["eventType"] for r in routes})
        self.assertEqual(len(routes), len({r["routingKey"] for r in routes}))
        self.assertEqual(len(routes), len({r["eventType"] for r in routes}))
        self.assertEqual({r["eventType"] for r in routes}, set(SCHEMA["properties"]["eventType"]["enum"]))
        for r in routes:
            self.assertTrue(valid_route(fixture(r), r["routingKey"]))
            self.assertFalse(valid_route(fixture(r), "workorder.reported"))

    def test_candidate_java_routes_match_registry(self):
        import re
        java = (ROOT / "member-service/src/main/java/com/fixops/member/notification/NotificationMessagingTopology.java").read_text()
        block = re.search(r"V4_CANDIDATE_ROUTES\s*=\s*List\.of\((.*?)\);", java, re.S)
        self.assertIsNotNone(block)
        self.assertEqual(sorted(re.findall(r'"([^"]+)"', block.group(1))),
                         sorted(r["routingKey"] for r in REGISTRY["routes"]))

    def test_invalid_envelopes(self):
        for r in REGISTRY["routes"]:
            base = fixture(r)
            for change in ({"schemaVersion": 3}, {"sourceService": "UNKNOWN"},
                           {"resourceType": "UNKNOWN"}, {"resourceId": 42},
                           {"resourceId": "9223372036854775808"}, {"resourceId": "01"},
                           {"resourceId": "0"}, {"resourceId": "1\n"}, {"eventId": "bad"},
                           {"occurredAt": "2026-02-30T00:00:00Z"}, {"occurredAt": "2026-12-10T09:00:00+09:00"},
                           {"recipients": ["11"]}, {"subject": {"token": "synthetic"}}):
                with self.subTest(event=r["eventType"], change=change):
                    self.assertFalse(VALIDATOR.is_valid(base | change))
            for key in base:
                self.assertFalse(VALIDATOR.is_valid({k: v for k, v in base.items() if k != key}))
            for other in REGISTRY["routes"]:
                if other["sourceService"] != r["sourceService"]:
                    self.assertFalse(VALIDATOR.is_valid(base | {"sourceService": other["sourceService"]}))
                if other["resourceType"] != r["resourceType"]:
                    self.assertFalse(VALIDATOR.is_valid(base | {"resourceType": other["resourceType"]}))

    def test_household_snapshot(self):
        route = next(r for r in REGISTRY["routes"] if r["eventType"] == "BOOKING_CONFIRMED")
        base = fixture(route)
        self.assertFalse(VALIDATOR.is_valid(base | {"complexId": None}))
        self.assertFalse(VALIDATOR.is_valid(base | {"subject": base["subject"] | {"requesterHomeLocationId": None}}))
        self.assertFalse(VALIDATOR.is_valid(base | {"subject": base["subject"] | {"requesterOccupancyVersion": None}}))
        self.assertTrue(VALIDATOR.is_valid(base | {"subject": base["subject"] | {"requesterOccupancyVersion": None, "requesterHomeLocationId": None}}))

    def test_legacy_schemas_still_present(self):
        for version in (1, 2, 3):
            legacy = json.loads((EVENTS / f"workorder-notification-v{version}.schema.json").read_text())
            Draft202012Validator.check_schema(legacy)
            self.assertEqual(legacy["properties"]["schemaVersion"]["const"], version)

if __name__ == "__main__":
    unittest.main()
