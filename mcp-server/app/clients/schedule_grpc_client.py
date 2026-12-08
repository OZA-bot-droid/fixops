import re
from datetime import date

import grpc

from app.core.config import get_settings


from fixops.schedule.v1 import (
    schedule_pb2,
    schedule_pb2_grpc,
)


class ScheduleGrpcClient:
#     def __init__(
#         self,
#         stub: schedule_pb2_grpc.ScheduleQueryServiceStub,
#     ) -> None:
#         self.stub = stub


#     async def get_available_slots(
#         self,
#         *,
#         asset_id: int,
#         target_date: str,
#         duration_minutes: int,
#     ) -> schedule_pb2.AvailabilityResponse:
#
#         if isinstance(asset_id, bool) or not isinstance(asset_id, int) or asset_id <= 0:
#             raise ValueError("asset_id must be positive")
#
#         if not isinstance(target_date, str) or not re.fullmatch(
#             r"\d{4}-\d{2}-\d{2}",
#             target_date,
#         ):
#             raise ValueError("Invalid date format")
#
#         try:
#             date.fromisoformat(target_date)
#         except ValueError as exc:
#             raise ValueError("Invalid date format") from exc
#
#         if (
#             isinstance(duration_minutes, bool)
#             or not isinstance(duration_minutes, int)
#             or duration_minutes <= 0
#         ):
#             raise ValueError("duration_minutes must be positive")
#
#         request = schedule_pb2.AvailabilityRequest(
#             asset_id=asset_id,
#             date=target_date,
#             duration_minutes=duration_minutes,
#         )
#
#         response = await self.stub.GetAvailableSlots(
#             request,
#             timeout=2.0,
#         )
#
#         return response

    def __init__(
        self,
        stub: schedule_pb2_grpc.ScheduleQueryServiceStub,
        *,
        service_key: str,
        timeout: float = 2.0,
    ) -> None:

        if len(service_key.encode("utf-8")) < 43:
            raise ValueError(
                "WorkOrder gRPC service key must be at least 43 bytes"
            )

        if not service_key.isascii():
            raise ValueError("Invalid service key format")

        if timeout <= 0:
            raise ValueError("timeout must be positive")

        self.stub = stub

        self.service_key = service_key

        self.timeout = timeout


    # 예약 가능 시간 조회
    async def get_available_slots(
        self,
        *,
        work_order_id: int,
        target_date: str,
        bearer: str,
        organization_id: int,
        complex_id: int | None = None,
    ) -> schedule_pb2.AvailabilityResponse:


        # 1. 작업지시 ID 검증
        self._validate_id(
            work_order_id,
            "work_order_id",
        )


        # 2. 조직 ID 검증
        self._validate_id(
            organization_id,
            "organization_id",
        )


        # 3. 선택적 단지 ID 검증
        if complex_id is not None:
            self._validate_id(
                complex_id,
                "complex_id",
            )


        # 4. 조회 날짜 검증
        self._validate_date(target_date)


        # 5. 사용자 인증 정보 검증
        if (
            not isinstance(bearer, str)
            or not bearer.startswith("Bearer ")
            or not bearer[7:].strip()
            or not bearer.isascii()
            or any(c.isspace() for c in bearer[7:])
        ):
            raise ValueError("Invalid bearer token")


        # 6. gRPC Metadata 생성
        metadata = self._build_metadata(
            bearer=bearer,
            organization_id=organization_id,
            complex_id=complex_id,
        )


        # 7. Proto 요청 객체 생성
        request = schedule_pb2.AvailabilityRequest(
            work_order_id=work_order_id,
            date=target_date,
        )


        # 8. Java gRPC Server 호출
        response = await self.stub.GetAvailableSlots(
            request,
            metadata=metadata,
            timeout=self.timeout,
        )


        return response


    # =====================================
    # gRPC Metadata 생성
    # =====================================

    def _build_metadata(
        self,
        *,
        bearer: str,
        organization_id: int,
        complex_id: int | None,
    ) -> tuple[tuple[str, str], ...]:

        metadata = [
            (
                "authorization",
                bearer,
            ),
            (
                "x-fixops-service",
                "mcp",
            ),
            (
                "x-fixops-service-key",
                self.service_key,
            ),
            (
                "x-organization-id",
                str(organization_id),
            ),
        ]


        # 아파트 조직의 단지 ID
        if complex_id is not None:

            metadata.append(
                (
                    "x-complex-id",
                    str(complex_id),
                )
            )


        return tuple(metadata)


    # =====================================
    # ID 검증
    # =====================================

    @staticmethod
    def _validate_id(
        value: int,
        name: str,
    ) -> None:

        if (
            isinstance(value, bool)
            or not isinstance(value, int)
            or value <= 0
            or value > 2**63 - 1
        ):

            raise ValueError(
                f"{name} must be a positive int64"
            )


    # =====================================
    # 날짜 검증
    # =====================================

    @staticmethod
    def _validate_date(
        target_date: str,
    ) -> None:

        if (
            not isinstance(target_date, str)
            or not re.fullmatch(
                r"[0-9]{4}-[0-9]{2}-[0-9]{2}",
                target_date,
            )
        ):

            raise ValueError("Invalid date format")


        try:

            date.fromisoformat(target_date)

        except ValueError as exc:

            raise ValueError(
                "Invalid date format"
            ) from exc


# =====================================
# gRPC Channel 생성
# =====================================

def create_schedule_grpc_channel() -> grpc.aio.Channel:

    settings = get_settings()

    # ========================================
    # 로컬 개발 환경 전용
    # ========================================
    if not re.fullmatch(
        r"(127\.0\.0\.1|localhost):[0-9]{1,5}",
        settings.workorder_grpc_target,
    ):
        raise ValueError(
            "Plaintext gRPC is restricted to local development"
        )

    return grpc.aio.insecure_channel(
        settings.workorder_grpc_target,
    )