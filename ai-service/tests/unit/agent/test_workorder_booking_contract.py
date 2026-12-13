import pytest

from app.integrations.workorder_arguments import validate_workorder_arguments
from app.integrations.booking_arguments import validate_booking_arguments
from app.integrations.workorder_response import validate_workorder_response
from app.integrations.booking_response import validate_booking_response


@pytest.mark.parametrize("args", [{"workOrderId": True}, {"workOrderId": 0},
                                  {"workOrderId": 42, "organizationId": 2}])
def test_workorder_invalid_arguments(args):
    with pytest.raises(ValueError):
        validate_workorder_arguments("get_work_order", args)


def test_booking_invalid_date():
    with pytest.raises(ValueError):
        validate_booking_arguments("get_available_slots", {"workOrderId": 42, "date": "2026-02-30"})


def workorder_payload():
    return {
        "ok": True, "toolName": "search_work_orders", "traceId": "test",
        "meta": {"sourceService": "workorder", "visibility": "complex",
                 "resourceIds": ["42"], "checkedAt": "2026-12-13T00:00:00Z"},
        "data": {"count": 1, "truncated": False, "items": [{
            "id": 42, "organizationId": 1, "complexId": 3, "locationId": 10,
            "assetId": None, "title": "pump", "status": "ASSIGNED", "priority": "HIGH",
            "createdAt": "2026-12-12T00:00:00Z", "updatedAt": "2026-12-13T00:00:00Z",
            "assignedTo": 99,
        }]},
    }


def test_workorder_valid_projection():
    result = validate_workorder_response("search_work_orders", {}, workorder_payload(),
                                        organization_id=1, complex_id=3)
    assert result["data"]["resourceId"] == "workorder:list"
    assert result["data"]["resourceIds"] == ["42"]
    assert "assignedTo" not in result["data"]["items"][0]


@pytest.mark.parametrize("field,value", [("organizationId", 2), ("complexId", 4), ("id", 43)])
def test_workorder_mismatched_resource(field, value):
    payload = workorder_payload()
    payload["data"]["items"][0][field] = value
    with pytest.raises(ValueError):
        validate_workorder_response("search_work_orders", {}, payload,
                                    organization_id=1, complex_id=3)


def booking_payload():
    return {
        "ok": True, "toolName": "get_available_slots", "traceId": "test",
        "meta": {"sourceService": "workorder", "resourceId": "42", "visibility": "complex",
                 "organizationId": 1, "complexId": 3, "operation": "BOOKING_WRITE",
                 "checkedAt": "2026-12-13T00:00:00Z"},
        "data": {"workOrderId": 42, "date": "2026-12-14", "timeZone": "Asia/Seoul",
                 "durationMinutes": 60, "slotIntervalMinutes": 30,
                 "checkedAt": "2026-12-13T00:00:00Z", "unavailableReason": None,
                 "slots": [{"startAt": "2026-12-14T00:00:00Z",
                            "endAt": "2026-12-14T01:00:00Z", "slotId": "private"}]},
    }


def test_booking_valid_projection():
    result = validate_booking_response("get_available_slots",
        {"workOrderId": 42, "date": "2026-12-14"}, booking_payload(),
        organization_id=1, complex_id=3)
    assert result["data"]["resourceId"] == "workorder:42"
    assert "slotId" not in result["data"]["slots"][0]


@pytest.mark.parametrize("section,key,value", [
    ("meta", "operation", "BOOKING_READ"), ("meta", "complexId", 4),
    ("data", "workOrderId", 43), ("data", "date", "2026-12-15"),
    ("data", "durationMinutes", 45), ("data", "slots", []),
])
def test_booking_rejects_inconsistent_response(section, key, value):
    payload = booking_payload()
    payload[section][key] = value
    with pytest.raises(ValueError):
        validate_booking_response("get_available_slots",
            {"workOrderId": 42, "date": "2026-12-14"}, payload,
            organization_id=1, complex_id=3)
