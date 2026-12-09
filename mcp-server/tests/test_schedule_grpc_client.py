from unittest.mock import AsyncMock
import pytest
from google.protobuf import descriptor_pb2
from app.clients.schedule_grpc_client import ScheduleGrpcClient
from fixops.schedule.v1 import schedule_pb2
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48


TEST_KEY = "test-only-" + ("a" * 43)


@pytest.fixture
def mock_stub():
    stub = type("MockStub", (), {})()
    stub.GetAvailableSlots = AsyncMock(return_value=schedule_pb2.AvailabilityResponse(
        work_order_id=100, date="2026-12-01", checked_at="2026-11-22T08:00:00Z",
        time_zone="Asia/Seoul", duration_minutes=60, slot_interval_minutes=30,
        unavailable_reason="No slots"))
    return stub


<<<<<<< HEAD
@pytest.fixture
def grpc_client(mock_stub):

    return ScheduleGrpcClient(
        mock_stub,
        service_key=TEST_KEY,
        timeout=2.0,
    )


@pytest.mark.asyncio
async def test_get_available_slots_success(grpc_client, mock_stub,):
    mock_stub.GetAvailableSlots.return_value = (
        schedule_pb2.AvailabilityResponse(
            work_order_id=3,
            date="2026-12-08",
            time_zone="Asia/Seoul",
            duration_minutes=60,
            slot_interval_minutes=30,

            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at="2026-12-08T00:00:00Z",
                    end_at="2026-12-08T01:00:00Z",
                ),
            ],

            checked_at="2026-12-07T09:00:00Z",
        )
    )

#     client = ScheduleGrpcClient(mock_stub)

    result = await grpc_client.get_available_slots(
        work_order_id=3,
        target_date="2026-12-08",
        bearer="Bearer test-token",
        organization_id=1,
        complex_id=3,
    )


    assert result.work_order_id == 3
    assert len(result.slots) == 1
    assert result.slots[0].slot_id == "slot-001"

    mock_stub.GetAvailableSlots.assert_awaited_once()

    args, kwargs = mock_stub.GetAvailableSlots.await_args

    request = args[0]

    assert request.work_order_id == 3
    assert request.date == "2026-12-08"
    assert kwargs["timeout"] == 2.0
=======
def test_generated_descriptor_matches_shared_contract():
    descriptor = descriptor_pb2.FileDescriptorProto.FromString(schedule_pb2.DESCRIPTOR.serialized_pb)
    request = next(m for m in descriptor.message_type if m.name == "AvailabilityRequest")
    assert {f.name:f.number for f in request.field} == {"date":2,"work_order_id":4}
    assert set(request.reserved_name)=={"asset_id","duration_minutes"}
    assert {(r.start,r.end) for r in request.reserved_range}=={(1,2),(3,4)}
    response = next(m for m in descriptor.message_type if m.name == "AvailabilityResponse")
    assert {f.name:f.number for f in response.field} == {
        "slots":1,"checked_at":2,"work_order_id":3,"date":5,"time_zone":6,
        "duration_minutes":7,"slot_interval_minutes":8,"unavailable_reason":9}
    assert "technician_id" in response.reserved_name
    assert descriptor.options.java_package=="com.fixops.workorder.grpc.v1"
>>>>>>> feature/bigchange

    metadata = dict(kwargs["metadata"])
    assert metadata["authorization"] == "Bearer test-token"
    assert metadata["x-fixops-service"] == "mcp"
    assert metadata["x-fixops-service-key"] == TEST_KEY
    assert metadata["x-organization-id"] == "1"
    assert metadata["x-complex-id"] == "3"


@pytest.mark.asyncio
<<<<<<< HEAD
async def test_invalid_work_order_id(grpc_client, mock_stub, ):
=======
@pytest.mark.parametrize("complex_id",[34,None])
async def test_get_available_slots_success(mock_stub,complex_id):
    context=DelegatedContext("test-token",12,complex_id)
    response=await ScheduleGrpcClient(mock_stub).get_available_slots(
        work_order_id=100,target_date="2026-12-01",context=context,service_key=KEY)
    assert response.work_order_id==100
    args,kwargs=mock_stub.GetAvailableSlots.await_args
    assert args[0].work_order_id==100 and args[0].date=="2026-12-01"
    assert kwargs["timeout"]==2.0
    expected={"authorization":"Bearer test-token","x-fixops-service":"mcp",
              "x-fixops-service-key":KEY,"x-organization-id":"12"}
    if complex_id is not None:
        expected["x-complex-id"]="34"
    assert dict(kwargs["metadata"])==expected
>>>>>>> feature/bigchange


@pytest.mark.asyncio
@pytest.mark.parametrize("changes",[
    {"work_order_id":0},{"work_order_id":True},{"work_order_id":2**63},
    {"target_date":"2026-02-30"},{"target_date":"2026-1-01"},
    {"service_key":""},{"service_key":"REPLACE_"+"x"*43},
    {"service_key":"x"*43+"\n"},{"context":None},
    {"context":DelegatedContext("bad\nJWT",12,34)},
    {"context":DelegatedContext("test-token",True,34)},
    {"context":DelegatedContext("test-token",12,0)},
])
async def test_invalid_request_never_calls_rpc(mock_stub,changes):
    args=dict(work_order_id=100,target_date="2026-12-01",context=CONTEXT,service_key=KEY)|changes
    with pytest.raises(ValueError):
<<<<<<< HEAD
        await grpc_client.get_available_slots(
            work_order_id=0,
            target_date="2026-12-08",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
        )

=======
        await ScheduleGrpcClient(mock_stub).get_available_slots(**args)
>>>>>>> feature/bigchange
    mock_stub.GetAvailableSlots.assert_not_awaited()


# @pytest.mark.asyncio
# async def test_invalid_asset_id(mock_stub):
#     client = ScheduleGrpcClient(mock_stub)
#
#     with pytest.raises(ValueError):
#         await client.get_available_slots(
#             asset_id=0,
#             target_date="2026-12-01",
#             duration_minutes=60,
#         )
#
#     mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
<<<<<<< HEAD
async def test_invalid_date(grpc_client, mock_stub):
#     client = ScheduleGrpcClient(mock_stub)

    with pytest.raises(ValueError):
        await grpc_client.get_available_slots(
            work_order_id=3,
            target_date="2026-02-30",
            bearer="Bearer test-token",
            organization_id=1,
            complex_id=3,
        )


    mock_stub.GetAvailableSlots.assert_not_awaited()


# @pytest.mark.asyncio
# async def test_invalid_duration(mock_stub):
#     client = ScheduleGrpcClient(mock_stub)
#
#     with pytest.raises(ValueError):
#         await client.get_available_slots(
#             asset_id=100,
#             target_date="2026-12-01",
#             duration_minutes=0,
#         )
#
#     mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_invalid_bearer(grpc_client,mock_stub, ):

    with pytest.raises(ValueError):

        await grpc_client.get_available_slots(
            work_order_id=3,
            target_date="2026-12-08",
            bearer="",
            organization_id=1,
            complex_id=3,
        )

    mock_stub.GetAvailableSlots.assert_not_awaited()


@pytest.mark.asyncio
async def test_without_complex_id(grpc_client, mock_stub,):

    await grpc_client.get_available_slots(
        work_order_id=3,
        target_date="2026-12-08",
        bearer="Bearer test-token",
        organization_id=2,
        complex_id=None,
    )

    _, kwargs = mock_stub.GetAvailableSlots.await_args

    metadata = dict(kwargs["metadata"])

    assert "x-complex-id" not in metadata


def test_invalid_service_key(mock_stub):

    with pytest.raises(ValueError):
        ScheduleGrpcClient(
            mock_stub,
            service_key="short",
        )
=======
@pytest.mark.parametrize("changes",[{"work_order_id":101},{"date":"2026-12-02"}])
async def test_response_scope_mismatch(mock_stub,changes):
    mock_stub.GetAvailableSlots.return_value=schedule_pb2.AvailabilityResponse(
        **(dict(work_order_id=100,date="2026-12-01")|changes))
    with pytest.raises(ValueError,match="Invalid schedule response scope"):
        await ScheduleGrpcClient(mock_stub).get_available_slots(
            work_order_id=100,target_date="2026-12-01",context=CONTEXT,service_key=KEY)


@pytest.mark.parametrize("changes", [
    {"time_zone":"Invalid/Zone"}, {"duration_minutes":0}, {"slot_interval_minutes":0},
    {"duration_minutes":45}, {"checked_at":"2026-11-22T08:00:00"},
    {"unavailable_reason":""}, {"unavailable_reason":"x"*201},
])
def test_invalid_schedule_response_metadata(changes):
    from app.clients.schedule_grpc_client import validate_response
    response=schedule_pb2.AvailabilityResponse(**(dict(
        work_order_id=100,date="2026-12-01",checked_at="2026-11-22T08:00:00Z",
        time_zone="Asia/Seoul",duration_minutes=60,slot_interval_minutes=30,
        unavailable_reason="No slots")|changes))
    with pytest.raises(ValueError,match="Invalid schedule response"):
        validate_response(response,100,"2026-12-01")


@pytest.mark.parametrize("variant",["valid","overlap","duplicate_id","duplicate_start","duration",
                                    "wrong_day","non_utc","reason","too_many"])
def test_slots_independently_validated(variant):
    from app.clients.schedule_grpc_client import validate_response
    slot=dict(slot_id="a",start_at="2026-12-01T00:00:00Z",end_at="2026-12-01T01:00:00Z")
    slots=[slot]
    if variant in ("overlap","duplicate_id","duplicate_start"):
        second=dict(slot_id="b",start_at="2026-12-01T00:30:00Z",end_at="2026-12-01T01:30:00Z")
        if variant=="duplicate_id": second["slot_id"]="a"
        if variant=="duplicate_start": second=slot|{"slot_id":"b"}
        slots.append(second)
    if variant=="duration": slots=[slot|{"end_at":"2026-12-01T00:30:00Z"}]
    if variant=="wrong_day": slots=[slot|{"start_at":"2026-12-02T00:00:00Z","end_at":"2026-12-02T01:00:00Z"}]
    if variant=="non_utc": slots=[slot|{"start_at":"2026-12-01T09:00:00+09:00"}]
    if variant=="too_many": slots=[slot]*1441
    response=schedule_pb2.AvailabilityResponse(work_order_id=100,date="2026-12-01",
        checked_at="2026-11-22T08:00:00Z",time_zone="Asia/Seoul",
        duration_minutes=60,slot_interval_minutes=30,slots=slots,
        unavailable_reason="No slots" if variant=="reason" else "")
    if variant in ("valid","overlap"):
        assert validate_response(response,100,"2026-12-01")==response
    else:
        with pytest.raises(ValueError,match="Invalid schedule response"):
            validate_response(response,100,"2026-12-01")
>>>>>>> feature/bigchange
