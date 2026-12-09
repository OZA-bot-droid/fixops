
import grpc
import pytest
import pytest_asyncio
from app.core.delegation import DelegatedContext

CONTEXT = DelegatedContext("test-token", 12, 34)
KEY = "g" * 48


from app.clients.schedule_grpc_client import ScheduleGrpcClient
from fixops.schedule.v1 import schedule_pb2
from fixops.schedule.v1 import schedule_pb2_grpc


# 테스트 전용 서비스 키
TEST_SERVICE_KEY = "a" * 43

# 공통 요청 데이터
REQUEST_ARGS = {
    "work_order_id": 3,
    "target_date": "2026-12-09",
    "bearer": "Bearer test-token",
    "organization_id": 1,
    "complex_id": 3,
}


# 테스트용 gRPC Server 구현
class MockScheduleService(
    schedule_pb2_grpc.ScheduleQueryServiceServicer
):

    async def GetAvailableSlots(self, request, context):
<<<<<<< HEAD

        metadata = dict(context.invocation_metadata())

        # 서비스 키 검증
        if (
            metadata.get("x-fixops-service-key")
            != TEST_SERVICE_KEY
        ):
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid service key",
=======
        metadata = dict(context.invocation_metadata())
        if any(metadata.get(k)!=v for k,v in {
            "authorization":"Bearer test-token","x-fixops-service":"mcp",
            "x-fixops-service-key":KEY,"x-organization-id":"12","x-complex-id":"34",
        }.items()):
            await context.abort(grpc.StatusCode.UNAUTHENTICATED,"Missing delegation")
        if request.work_order_id == 999:
            await context.abort(
                grpc.StatusCode.NOT_FOUND,
                "WorkOrder not found",
>>>>>>> feature/bigchange
            )

        # 호출 서비스 검증
        if metadata.get("x-fixops-service") != "mcp":
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid service",
            )

        # 사용자 인증 정보 검증
        if (
            metadata.get("authorization")
            != "Bearer test-token"
        ):
            await context.abort(
                grpc.StatusCode.UNAUTHENTICATED,
                "Invalid authorization",
            )

        # 조직 범위 검증
        if metadata.get("x-organization-id") != "1":
            await context.abort(
                grpc.StatusCode.PERMISSION_DENIED,
                "Invalid organization",
            )

        # 단지 범위 검증
        if metadata.get("x-complex-id") != "3":
            await context.abort(
                grpc.StatusCode.PERMISSION_DENIED,
                "Invalid complex",
            )

        # 존재하지 않는 작업지시
        if request.work_order_id != 3:

            context.set_trailing_metadata(
                (
                    (
                        "fixops-error-code",
                        "RESOURCE_NOT_FOUND",
                    ),
                )
            )

            await context.abort(
                grpc.StatusCode.NOT_FOUND,
                "Work order not found",
            )

        # 정상 응답
        return schedule_pb2.AvailabilityResponse(
            work_order_id=request.work_order_id,
            date=request.date,
            time_zone="Asia/Seoul",
            duration_minutes=60,
            slot_interval_minutes=30,
            checked_at="2026-12-08T08:00:00Z",
            slots=[
                schedule_pb2.AvailableSlot(
                    slot_id="slot-001",
                    start_at=f"{request.date}T00:00:00Z",
                    end_at=f"{request.date}T01:00:00Z",
                ),
            ],
<<<<<<< HEAD
=======
            checked_at="2026-11-22T08:00:00Z",
            work_order_id=request.work_order_id, date=request.date,
            time_zone="Asia/Seoul", duration_minutes=60, slot_interval_minutes=30,
>>>>>>> feature/bigchange
        )


# 테스트용 gRPC Server 실행 및 종료
@pytest_asyncio.fixture
async def grpc_server():

    server = grpc.aio.server()

    schedule_pb2_grpc.add_ScheduleQueryServiceServicer_to_server(
        MockScheduleService(),
        server,
    )

    # OS에서 사용 가능한 임시 포트를 자동 할당
    port = server.add_insecure_port("127.0.0.1:0")

    await server.start()

    try:
        yield f"127.0.0.1:{port}"

    finally:
        await server.stop(grace=0)


# 1. 실제 gRPC Channel 정상 호출
@pytest.mark.asyncio
async def test_real_grpc_channel_success(grpc_server):

<<<<<<< HEAD
    async with grpc.aio.insecure_channel(
        grpc_server
    ) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel
=======
        response = await client.get_available_slots(
            work_order_id=100,
            target_date="2026-12-01",
            context=CONTEXT,
            service_key=KEY,
>>>>>>> feature/bigchange
        )

        client = ScheduleGrpcClient(
            stub,
            service_key=TEST_SERVICE_KEY,
            timeout=2.0,
        )

        response = await client.get_available_slots(
            **REQUEST_ARGS,
        )

        assert response.work_order_id == 3
        assert response.date == "2026-12-09"
        assert response.time_zone == "Asia/Seoul"
        assert response.duration_minutes == 60
        assert response.slot_interval_minutes == 30

        assert len(response.slots) == 1

        slot = response.slots[0]

        assert slot.slot_id == "slot-001"
        assert slot.start_at == "2026-12-09T00:00:00Z"
        assert slot.end_at == "2026-12-09T01:00:00Z"


# 2. 존재하지 않는 WorkOrder 조회
@pytest.mark.asyncio
async def test_real_grpc_channel_not_found(grpc_server):

    async with grpc.aio.insecure_channel(
        grpc_server
    ) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel
        )

        client = ScheduleGrpcClient(
            stub,
            service_key=TEST_SERVICE_KEY,
            timeout=2.0,
        )

        invalid_args = {
            **REQUEST_ARGS,
            "work_order_id": 999999,
        }

        with pytest.raises(grpc.aio.AioRpcError) as exc_info:

            await client.get_available_slots(
<<<<<<< HEAD
                **invalid_args,
=======
                work_order_id=999,
                target_date="2026-12-01",
                context=CONTEXT,
                service_key=KEY,
>>>>>>> feature/bigchange
            )

        error = exc_info.value

        assert error.code() == grpc.StatusCode.NOT_FOUND

        metadata = dict(error.trailing_metadata())

        assert (
            metadata["fixops-error-code"]
            == "RESOURCE_NOT_FOUND"
        )

# 잘못된 서비스 키 테스트
@pytest.mark.asyncio
async def test_real_grpc_channel_invalid_service_key(
    grpc_server,
):
    async with grpc.aio.insecure_channel(
        grpc_server
    ) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel
        )

        client = ScheduleGrpcClient(
            stub,
            service_key="b" * 43,
            timeout=2.0,
        )

        with pytest.raises(grpc.aio.AioRpcError) as exc_info:

            await client.get_available_slots(
                **REQUEST_ARGS,
            )

        assert (
            exc_info.value.code()
            == grpc.StatusCode.UNAUTHENTICATED
        )


# 잘못된 조직 접근
@pytest.mark.asyncio
async def test_real_grpc_channel_permission_denied(
    grpc_server,
):
    async with grpc.aio.insecure_channel(
        grpc_server
    ) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel
        )

        client = ScheduleGrpcClient(
            stub,
            service_key=TEST_SERVICE_KEY,
            timeout=2.0,
        )

        invalid_args = {
            **REQUEST_ARGS,
            "organization_id": 999,
        }

        with pytest.raises(grpc.aio.AioRpcError) as exc_info:

            await client.get_available_slots(
                **invalid_args,
            )

        assert (
            exc_info.value.code()
            == grpc.StatusCode.PERMISSION_DENIED
        )


