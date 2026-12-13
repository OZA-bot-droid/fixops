from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class AvailabilityRequest(_message.Message):
    __slots__ = ("date", "work_order_id")
    DATE_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    date: str
    work_order_id: int
    def __init__(self, date: _Optional[str] = ..., work_order_id: _Optional[int] = ...) -> None: ...

class AvailabilityResponse(_message.Message):
    __slots__ = ("slots", "checked_at", "work_order_id", "date", "time_zone", "duration_minutes", "slot_interval_minutes", "unavailable_reason")
    SLOTS_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    DATE_FIELD_NUMBER: _ClassVar[int]
    TIME_ZONE_FIELD_NUMBER: _ClassVar[int]
    DURATION_MINUTES_FIELD_NUMBER: _ClassVar[int]
    SLOT_INTERVAL_MINUTES_FIELD_NUMBER: _ClassVar[int]
    UNAVAILABLE_REASON_FIELD_NUMBER: _ClassVar[int]
    slots: _containers.RepeatedCompositeFieldContainer[AvailableSlot]
    checked_at: str
    work_order_id: int
    date: str
    time_zone: str
    duration_minutes: int
    slot_interval_minutes: int
    unavailable_reason: str
    def __init__(self, slots: _Optional[_Iterable[_Union[AvailableSlot, _Mapping]]] = ..., checked_at: _Optional[str] = ..., work_order_id: _Optional[int] = ..., date: _Optional[str] = ..., time_zone: _Optional[str] = ..., duration_minutes: _Optional[int] = ..., slot_interval_minutes: _Optional[int] = ..., unavailable_reason: _Optional[str] = ...) -> None: ...

class AvailableSlot(_message.Message):
    __slots__ = ("slot_id", "start_at", "end_at")
    SLOT_ID_FIELD_NUMBER: _ClassVar[int]
    START_AT_FIELD_NUMBER: _ClassVar[int]
    END_AT_FIELD_NUMBER: _ClassVar[int]
    slot_id: str
    start_at: str
    end_at: str
    def __init__(self, slot_id: _Optional[str] = ..., start_at: _Optional[str] = ..., end_at: _Optional[str] = ...) -> None: ...

class ScheduleSearchRequest(_message.Message):
    __slots__ = ("location_id", "asset_id", "technician_id", "status", "from_at", "to_at", "page", "size", "sort")
    LOCATION_ID_FIELD_NUMBER: _ClassVar[int]
    ASSET_ID_FIELD_NUMBER: _ClassVar[int]
    TECHNICIAN_ID_FIELD_NUMBER: _ClassVar[int]
    STATUS_FIELD_NUMBER: _ClassVar[int]
    FROM_AT_FIELD_NUMBER: _ClassVar[int]
    TO_AT_FIELD_NUMBER: _ClassVar[int]
    PAGE_FIELD_NUMBER: _ClassVar[int]
    SIZE_FIELD_NUMBER: _ClassVar[int]
    SORT_FIELD_NUMBER: _ClassVar[int]
    location_id: int
    asset_id: int
    technician_id: int
    status: str
    from_at: str
    to_at: str
    page: int
    size: int
    sort: str
    def __init__(self, location_id: _Optional[int] = ..., asset_id: _Optional[int] = ..., technician_id: _Optional[int] = ..., status: _Optional[str] = ..., from_at: _Optional[str] = ..., to_at: _Optional[str] = ..., page: _Optional[int] = ..., size: _Optional[int] = ..., sort: _Optional[str] = ...) -> None: ...

class SchedulePageResponse(_message.Message):
    __slots__ = ("schedules", "page", "size", "total_elements", "total_pages", "checked_at")
    SCHEDULES_FIELD_NUMBER: _ClassVar[int]
    PAGE_FIELD_NUMBER: _ClassVar[int]
    SIZE_FIELD_NUMBER: _ClassVar[int]
    TOTAL_ELEMENTS_FIELD_NUMBER: _ClassVar[int]
    TOTAL_PAGES_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    schedules: _containers.RepeatedCompositeFieldContainer[ScheduleItem]
    page: int
    size: int
    total_elements: int
    total_pages: int
    checked_at: str
    def __init__(self, schedules: _Optional[_Iterable[_Union[ScheduleItem, _Mapping]]] = ..., page: _Optional[int] = ..., size: _Optional[int] = ..., total_elements: _Optional[int] = ..., total_pages: _Optional[int] = ..., checked_at: _Optional[str] = ...) -> None: ...

class GetScheduleRequest(_message.Message):
    __slots__ = ("schedule_id",)
    SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    schedule_id: int
    def __init__(self, schedule_id: _Optional[int] = ...) -> None: ...

class ScheduleResponse(_message.Message):
    __slots__ = ("schedule", "checked_at")
    SCHEDULE_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    schedule: ScheduleItem
    checked_at: str
    def __init__(self, schedule: _Optional[_Union[ScheduleItem, _Mapping]] = ..., checked_at: _Optional[str] = ...) -> None: ...

class ScheduleItem(_message.Message):
    __slots__ = ("schedule_id", "work_order_id", "work_order_title", "organization_id", "complex_id", "location_id", "asset_id", "work_order_status", "start_at", "end_at", "status", "confirmed_at", "cancelled_at", "completed_at", "created_at", "updated_at", "can_cancel", "overdue", "delay_risk", "request_reason", "cancellation_reason", "technician_name", "requested_by_name")
    SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_TITLE_FIELD_NUMBER: _ClassVar[int]
    ORGANIZATION_ID_FIELD_NUMBER: _ClassVar[int]
    COMPLEX_ID_FIELD_NUMBER: _ClassVar[int]
    LOCATION_ID_FIELD_NUMBER: _ClassVar[int]
    ASSET_ID_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_STATUS_FIELD_NUMBER: _ClassVar[int]
    START_AT_FIELD_NUMBER: _ClassVar[int]
    END_AT_FIELD_NUMBER: _ClassVar[int]
    STATUS_FIELD_NUMBER: _ClassVar[int]
    CONFIRMED_AT_FIELD_NUMBER: _ClassVar[int]
    CANCELLED_AT_FIELD_NUMBER: _ClassVar[int]
    COMPLETED_AT_FIELD_NUMBER: _ClassVar[int]
    CREATED_AT_FIELD_NUMBER: _ClassVar[int]
    UPDATED_AT_FIELD_NUMBER: _ClassVar[int]
    CAN_CANCEL_FIELD_NUMBER: _ClassVar[int]
    OVERDUE_FIELD_NUMBER: _ClassVar[int]
    DELAY_RISK_FIELD_NUMBER: _ClassVar[int]
    REQUEST_REASON_FIELD_NUMBER: _ClassVar[int]
    CANCELLATION_REASON_FIELD_NUMBER: _ClassVar[int]
    TECHNICIAN_NAME_FIELD_NUMBER: _ClassVar[int]
    REQUESTED_BY_NAME_FIELD_NUMBER: _ClassVar[int]
    schedule_id: int
    work_order_id: int
    work_order_title: str
    organization_id: int
    complex_id: int
    location_id: int
    asset_id: int
    work_order_status: str
    start_at: str
    end_at: str
    status: str
    confirmed_at: str
    cancelled_at: str
    completed_at: str
    created_at: str
    updated_at: str
    can_cancel: bool
    overdue: bool
    delay_risk: bool
    request_reason: str
    cancellation_reason: str
    technician_name: str
    requested_by_name: str
    def __init__(self, schedule_id: _Optional[int] = ..., work_order_id: _Optional[int] = ..., work_order_title: _Optional[str] = ..., organization_id: _Optional[int] = ..., complex_id: _Optional[int] = ..., location_id: _Optional[int] = ..., asset_id: _Optional[int] = ..., work_order_status: _Optional[str] = ..., start_at: _Optional[str] = ..., end_at: _Optional[str] = ..., status: _Optional[str] = ..., confirmed_at: _Optional[str] = ..., cancelled_at: _Optional[str] = ..., completed_at: _Optional[str] = ..., created_at: _Optional[str] = ..., updated_at: _Optional[str] = ..., can_cancel: _Optional[bool] = ..., overdue: _Optional[bool] = ..., delay_risk: _Optional[bool] = ..., request_reason: _Optional[str] = ..., cancellation_reason: _Optional[str] = ..., technician_name: _Optional[str] = ..., requested_by_name: _Optional[str] = ...) -> None: ...

class WorkOrderSchedulesRequest(_message.Message):
    __slots__ = ("work_order_id", "limit")
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    work_order_id: int
    limit: int
    def __init__(self, work_order_id: _Optional[int] = ..., limit: _Optional[int] = ...) -> None: ...

class WorkOrderSchedulesResponse(_message.Message):
    __slots__ = ("work_order_id", "schedules", "count", "truncated", "checked_at")
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    SCHEDULES_FIELD_NUMBER: _ClassVar[int]
    COUNT_FIELD_NUMBER: _ClassVar[int]
    TRUNCATED_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    work_order_id: int
    schedules: _containers.RepeatedCompositeFieldContainer[ScheduleItem]
    count: int
    truncated: bool
    checked_at: str
    def __init__(self, work_order_id: _Optional[int] = ..., schedules: _Optional[_Iterable[_Union[ScheduleItem, _Mapping]]] = ..., count: _Optional[int] = ..., truncated: _Optional[bool] = ..., checked_at: _Optional[str] = ...) -> None: ...

class ReportBookingContextRequest(_message.Message):
    __slots__ = ("report_id",)
    REPORT_ID_FIELD_NUMBER: _ClassVar[int]
    report_id: int
    def __init__(self, report_id: _Optional[int] = ...) -> None: ...

class ReportBookingContextResponse(_message.Message):
    __slots__ = ("report_id", "report_status", "work_order_id", "work_order_title", "work_order_status", "estimated_duration_minutes", "booking_owner_role", "has_active_schedule", "active_schedule_id", "can_request_booking", "unavailable_reason", "booking_state", "display_schedule_id", "display_schedule_status", "display_schedule_start_at", "display_schedule_end_at", "schedule_history_count", "checked_at", "technician_name")
    REPORT_ID_FIELD_NUMBER: _ClassVar[int]
    REPORT_STATUS_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_TITLE_FIELD_NUMBER: _ClassVar[int]
    WORK_ORDER_STATUS_FIELD_NUMBER: _ClassVar[int]
    ESTIMATED_DURATION_MINUTES_FIELD_NUMBER: _ClassVar[int]
    BOOKING_OWNER_ROLE_FIELD_NUMBER: _ClassVar[int]
    HAS_ACTIVE_SCHEDULE_FIELD_NUMBER: _ClassVar[int]
    ACTIVE_SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    CAN_REQUEST_BOOKING_FIELD_NUMBER: _ClassVar[int]
    UNAVAILABLE_REASON_FIELD_NUMBER: _ClassVar[int]
    BOOKING_STATE_FIELD_NUMBER: _ClassVar[int]
    DISPLAY_SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    DISPLAY_SCHEDULE_STATUS_FIELD_NUMBER: _ClassVar[int]
    DISPLAY_SCHEDULE_START_AT_FIELD_NUMBER: _ClassVar[int]
    DISPLAY_SCHEDULE_END_AT_FIELD_NUMBER: _ClassVar[int]
    SCHEDULE_HISTORY_COUNT_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    TECHNICIAN_NAME_FIELD_NUMBER: _ClassVar[int]
    report_id: int
    report_status: str
    work_order_id: int
    work_order_title: str
    work_order_status: str
    estimated_duration_minutes: int
    booking_owner_role: str
    has_active_schedule: bool
    active_schedule_id: int
    can_request_booking: bool
    unavailable_reason: str
    booking_state: str
    display_schedule_id: int
    display_schedule_status: str
    display_schedule_start_at: str
    display_schedule_end_at: str
    schedule_history_count: int
    checked_at: str
    technician_name: str
    def __init__(self, report_id: _Optional[int] = ..., report_status: _Optional[str] = ..., work_order_id: _Optional[int] = ..., work_order_title: _Optional[str] = ..., work_order_status: _Optional[str] = ..., estimated_duration_minutes: _Optional[int] = ..., booking_owner_role: _Optional[str] = ..., has_active_schedule: _Optional[bool] = ..., active_schedule_id: _Optional[int] = ..., can_request_booking: _Optional[bool] = ..., unavailable_reason: _Optional[str] = ..., booking_state: _Optional[str] = ..., display_schedule_id: _Optional[int] = ..., display_schedule_status: _Optional[str] = ..., display_schedule_start_at: _Optional[str] = ..., display_schedule_end_at: _Optional[str] = ..., schedule_history_count: _Optional[int] = ..., checked_at: _Optional[str] = ..., technician_name: _Optional[str] = ...) -> None: ...

class ReportBookingHistoryRequest(_message.Message):
    __slots__ = ("report_id", "page", "size")
    REPORT_ID_FIELD_NUMBER: _ClassVar[int]
    PAGE_FIELD_NUMBER: _ClassVar[int]
    SIZE_FIELD_NUMBER: _ClassVar[int]
    report_id: int
    page: int
    size: int
    def __init__(self, report_id: _Optional[int] = ..., page: _Optional[int] = ..., size: _Optional[int] = ...) -> None: ...

class ReportBookingHistoryItem(_message.Message):
    __slots__ = ("schedule_id", "status", "start_at", "end_at")
    SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    STATUS_FIELD_NUMBER: _ClassVar[int]
    START_AT_FIELD_NUMBER: _ClassVar[int]
    END_AT_FIELD_NUMBER: _ClassVar[int]
    schedule_id: int
    status: str
    start_at: str
    end_at: str
    def __init__(self, schedule_id: _Optional[int] = ..., status: _Optional[str] = ..., start_at: _Optional[str] = ..., end_at: _Optional[str] = ...) -> None: ...

class ReportBookingHistoryResponse(_message.Message):
    __slots__ = ("report_id", "schedules", "page", "size", "total_elements", "total_pages", "checked_at")
    REPORT_ID_FIELD_NUMBER: _ClassVar[int]
    SCHEDULES_FIELD_NUMBER: _ClassVar[int]
    PAGE_FIELD_NUMBER: _ClassVar[int]
    SIZE_FIELD_NUMBER: _ClassVar[int]
    TOTAL_ELEMENTS_FIELD_NUMBER: _ClassVar[int]
    TOTAL_PAGES_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    report_id: int
    schedules: _containers.RepeatedCompositeFieldContainer[ReportBookingHistoryItem]
    page: int
    size: int
    total_elements: int
    total_pages: int
    checked_at: str
    def __init__(self, report_id: _Optional[int] = ..., schedules: _Optional[_Iterable[_Union[ReportBookingHistoryItem, _Mapping]]] = ..., page: _Optional[int] = ..., size: _Optional[int] = ..., total_elements: _Optional[int] = ..., total_pages: _Optional[int] = ..., checked_at: _Optional[str] = ...) -> None: ...

class ClosedDaysRequest(_message.Message):
    __slots__ = ("year", "month", "location_id")
    YEAR_FIELD_NUMBER: _ClassVar[int]
    MONTH_FIELD_NUMBER: _ClassVar[int]
    LOCATION_ID_FIELD_NUMBER: _ClassVar[int]
    year: int
    month: int
    location_id: int
    def __init__(self, year: _Optional[int] = ..., month: _Optional[int] = ..., location_id: _Optional[int] = ...) -> None: ...

class ClosedDay(_message.Message):
    __slots__ = ("date", "reason", "name")
    DATE_FIELD_NUMBER: _ClassVar[int]
    REASON_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    date: str
    reason: str
    name: str
    def __init__(self, date: _Optional[str] = ..., reason: _Optional[str] = ..., name: _Optional[str] = ...) -> None: ...

class ClosedDaysResponse(_message.Message):
    __slots__ = ("year", "month", "calendar_ready", "last_success_at", "closed_days", "checked_at")
    YEAR_FIELD_NUMBER: _ClassVar[int]
    MONTH_FIELD_NUMBER: _ClassVar[int]
    CALENDAR_READY_FIELD_NUMBER: _ClassVar[int]
    LAST_SUCCESS_AT_FIELD_NUMBER: _ClassVar[int]
    CLOSED_DAYS_FIELD_NUMBER: _ClassVar[int]
    CHECKED_AT_FIELD_NUMBER: _ClassVar[int]
    year: int
    month: int
    calendar_ready: bool
    last_success_at: str
    closed_days: _containers.RepeatedCompositeFieldContainer[ClosedDay]
    checked_at: str
    def __init__(self, year: _Optional[int] = ..., month: _Optional[int] = ..., calendar_ready: _Optional[bool] = ..., last_success_at: _Optional[str] = ..., closed_days: _Optional[_Iterable[_Union[ClosedDay, _Mapping]]] = ..., checked_at: _Optional[str] = ...) -> None: ...

class CreateScheduleRequest(_message.Message):
    __slots__ = ("work_order_id", "start_at", "end_at", "reason", "idempotency_key", "confirmation_token")
    WORK_ORDER_ID_FIELD_NUMBER: _ClassVar[int]
    START_AT_FIELD_NUMBER: _ClassVar[int]
    END_AT_FIELD_NUMBER: _ClassVar[int]
    REASON_FIELD_NUMBER: _ClassVar[int]
    IDEMPOTENCY_KEY_FIELD_NUMBER: _ClassVar[int]
    CONFIRMATION_TOKEN_FIELD_NUMBER: _ClassVar[int]
    work_order_id: int
    start_at: str
    end_at: str
    reason: str
    idempotency_key: str
    confirmation_token: str
    def __init__(self, work_order_id: _Optional[int] = ..., start_at: _Optional[str] = ..., end_at: _Optional[str] = ..., reason: _Optional[str] = ..., idempotency_key: _Optional[str] = ..., confirmation_token: _Optional[str] = ...) -> None: ...

class CancelScheduleRequest(_message.Message):
    __slots__ = ("schedule_id", "reason", "idempotency_key", "confirmation_token")
    SCHEDULE_ID_FIELD_NUMBER: _ClassVar[int]
    REASON_FIELD_NUMBER: _ClassVar[int]
    IDEMPOTENCY_KEY_FIELD_NUMBER: _ClassVar[int]
    CONFIRMATION_TOKEN_FIELD_NUMBER: _ClassVar[int]
    schedule_id: int
    reason: str
    idempotency_key: str
    confirmation_token: str
    def __init__(self, schedule_id: _Optional[int] = ..., reason: _Optional[str] = ..., idempotency_key: _Optional[str] = ..., confirmation_token: _Optional[str] = ...) -> None: ...

class ScheduleCommandResponse(_message.Message):
    __slots__ = ("schedule", "processed_at")
    SCHEDULE_FIELD_NUMBER: _ClassVar[int]
    PROCESSED_AT_FIELD_NUMBER: _ClassVar[int]
    schedule: ScheduleItem
    processed_at: str
    def __init__(self, schedule: _Optional[_Union[ScheduleItem, _Mapping]] = ..., processed_at: _Optional[str] = ...) -> None: ...
