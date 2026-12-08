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
