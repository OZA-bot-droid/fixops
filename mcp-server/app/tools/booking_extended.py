from typing import Annotated, Any, Literal

# ==================================================
# AI에서 호출할 수 있는 신규 조회 Tool 8개를 등록
# ==================================================


from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
)

from mcp.server.mcpserver import Context

from app.services.booking_grpc_executor import (
    execute_booking_query,
)


MAX_INT64 = 2**63 - 1

MAX_INT32 = 2**31 - 1


PositiveId = Annotated[
    int,
    Field(
        gt=0,
        le=MAX_INT64,
        strict=True,
    ),
]


PageNumber = Annotated[
    int,
    Field(
        ge=0,
        le=MAX_INT32,
        strict=True,
    ),
]


PageSize = Annotated[
    int,
    Field(
        ge=1,
        le=20,
        strict=True,
    ),
]


HistoryLimit = Annotated[
    int,
    Field(
        ge=1,
        le=100,
        strict=True,
    ),
]


ScheduleStatus = Literal[
    "PENDING",
    "COUNTER_PROPOSED",
    "CONFIRMED",
    "REJECTED",
    "CANCELLED",
    "COMPLETED",
    "EXPIRED",
]


ScheduleSort = Literal[
    "startAt,asc",
    "startAt,desc",
    "createdAt,asc",
    "createdAt,desc",
    "updatedAt,asc",
    "updatedAt,desc",
]


# 기술자 및 요청자 예약 목록 검색 조건
class PersonalScheduleFilters(BaseModel):

    model_config = ConfigDict(
        strict=True,
        extra="forbid",
        populate_by_name=True,
    )

    location_id: PositiveId | None = Field(
        default=None,
        alias="locationId",
    )

    asset_id: PositiveId | None = Field(
        default=None,
        alias="assetId",
    )

    status: ScheduleStatus | None = None

    from_at: str | None = Field(
        default=None,
        alias="fromAt",
        max_length=40,
    )

    to_at: str | None = Field(
        default=None,
        alias="toAt",
        max_length=40,
    )

    page: PageNumber = 0

    size: PageSize = 10

    sort: ScheduleSort = "startAt,asc"


# 관리자 전용 검색 조건
class AdminScheduleFilters(PersonalScheduleFilters):

    technician_id: PositiveId | None = Field(
        default=None,
        alias="technicianId",
    )


def register_extended(mcp: Any) -> None:

    # =====================================
    # 1. 관리자 방문 예약 목록
    # =====================================

    @mcp.tool()
    async def list_schedules(
        filters: AdminScheduleFilters | None = None,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """관리 권한이 있는 조직 및 단지의 방문 예약 목록을 조회한다."""

        arguments = (
            filters or AdminScheduleFilters()
        ).model_dump(exclude_none=True)

        return await execute_booking_query(
            "list_schedules",
            headers=ctx.headers,
            **arguments,
        )


    # =====================================
    # 2. 기술자 본인 방문 예약 목록
    # =====================================

    @mcp.tool()
    async def list_my_schedules(
        filters: PersonalScheduleFilters | None = None,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """기술자 본인에게 배정된 방문 예약 목록을 조회한다."""

        arguments = (
            filters or PersonalScheduleFilters()
        ).model_dump(exclude_none=True)

        return await execute_booking_query(
            "list_my_schedules",
            headers=ctx.headers,
            **arguments,
        )


    # =====================================
    # 3. 요청자 본인 방문 예약 목록
    # =====================================

    @mcp.tool()
    async def list_requested_schedules(
        filters: PersonalScheduleFilters | None = None,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """현재 인증 사용자가 요청한 방문 예약 목록을 조회한다."""

        arguments = (
            filters or PersonalScheduleFilters()
        ).model_dump(exclude_none=True)

        return await execute_booking_query(
            "list_requested_schedules",
            headers=ctx.headers,
            **arguments,
        )


    # =====================================
    # 4. 방문 예약 상세
    # =====================================

    @mcp.tool()
    async def get_schedule(
        scheduleId: PositiveId,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """조회 권한이 있는 개별 방문 예약의 상세 정보를 조회한다."""

        return await execute_booking_query(
            "get_schedule",
            headers=ctx.headers,
            schedule_id=scheduleId,
        )


    # =====================================
    # 5. 작업지시별 방문 예약 이력
    # =====================================

    @mcp.tool()
    async def get_work_order_schedules(
        workOrderId: PositiveId,
        limit: HistoryLimit = 20,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """조회 권한이 있는 작업지시의 방문 예약 이력을 조회한다."""

        return await execute_booking_query(
            "get_work_order_schedules",
            headers=ctx.headers,
            work_order_id=workOrderId,
            limit=limit,
        )


    # =====================================
    # 6. 신고 기반 방문 예약 정보
    # =====================================

    @mcp.tool()
    async def get_report_booking_context(
        reportId: PositiveId,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """본인 신고에 연결된 작업과 방문 예약 가능 여부를 조회한다."""

        return await execute_booking_query(
            "get_report_booking_context",
            headers=ctx.headers,
            report_id=reportId,
        )


    # =====================================
    # 7. 신고별 방문 예약 이력
    # =====================================

    @mcp.tool()
    async def get_report_booking_history(
        reportId: PositiveId,
        page: PageNumber = 0,
        size: PageSize = 5,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """현재 사용자가 조회 권한을 가진 신고의 방문 예약 이력을 조회한다."""

        return await execute_booking_query(
            "get_report_booking_history",
            headers=ctx.headers,
            report_id=reportId,
            page=page,
            size=size,
        )


    # =====================================
    # 8. 월별 방문 예약 제한 날짜
    # =====================================

    @mcp.tool()
    async def get_closed_days(
        year: Annotated[
            int,
            Field(
                ge=1,
                le=9999,
                strict=True,
            ),
        ],
        month: Annotated[
            int,
            Field(
                ge=1,
                le=12,
                strict=True,
            ),
        ],
        locationId: PositiveId | None = None,
        *,
        ctx: Context,
    ) -> dict[str, Any]:

        """
        주말 및 공휴일 정책에 따른 월별 방문 예약 제한 날짜를 조회한다.
        calendarReady가 false이면 공휴일 정보가 준비되지 않은 상태이다.
        제한 날짜에 포함되지 않았더라도 실제 예약 가능 시간은 별도로 조회해야 한다.
        """

        return await execute_booking_query(
            "get_closed_days",
            headers=ctx.headers,
            year=year,
            month=month,
            location_id=locationId,
        )