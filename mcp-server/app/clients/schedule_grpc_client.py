import re
from datetime import date

from fixops.schedule.v1 import (
    schedule_pb2,
    schedule_pb2_grpc,
)


class ScheduleGrpcClient:
    def __init__(
        self,
        stub: schedule_pb2_grpc.ScheduleQueryServiceStub,
    ) -> None:
        self.stub = stub

    async def get_available_slots(
        self,
        *,
        asset_id: int,
        target_date: str,
        duration_minutes: int,
    ) -> schedule_pb2.AvailabilityResponse:

        if isinstance(asset_id, bool) or not isinstance(asset_id, int) or asset_id <= 0:
            raise ValueError("asset_id must be positive")

        if not isinstance(target_date, str) or not re.fullmatch(
            r"\d{4}-\d{2}-\d{2}",
            target_date,
        ):
            raise ValueError("Invalid date format")

        try:
            date.fromisoformat(target_date)
        except ValueError as exc:
            raise ValueError("Invalid date format") from exc

        if (
            isinstance(duration_minutes, bool)
            or not isinstance(duration_minutes, int)
            or duration_minutes <= 0
        ):
            raise ValueError("duration_minutes must be positive")

        request = schedule_pb2.AvailabilityRequest(
            asset_id=asset_id,
            date=target_date,
            duration_minutes=duration_minutes,
        )

        response = await self.stub.GetAvailableSlots(
            request,
            timeout=2.0,
        )

        return response