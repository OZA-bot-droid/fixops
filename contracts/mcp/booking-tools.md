# Booking MCP Tool 계약 (3-3/3-5 연동 검토본)

조회 9개 + 사용자 확인된 변경 gateway 1개. 예약 변경에 REST fallback을 사용하지 않는다.
기준: `contracts/proto/fixops/schedule/v1/schedule.proto`, 확인 가능한 `mcp-server/app/tools/booking.py`, 3-3/3-5 사용자 로컬 테스트 결과, 3-5 선택 적용 `app/tools/booking_confirmed.py` 및 AI 연동 패치의 read catalog. **원격 브랜치에서 3-3 신규 Python executor/client 전체 파일을 확인할 수 없었으므로**, 확장 Tool의 camelCase 인자/반환 봉투는 아래 연동안과 로컬 `tools/list` 및 실제 응답을 대조해 확정한다. Proto 필드 번호는 기존 계약을 그대로 사용한다.

## 1. Tool ↔ RPC

| Tool | RPC | 입력(물음표=선택) | 호출 권한/범위 |
|---|---|---|---|
| get_available_slots | GetAvailableSlots | workOrderId, date | 해당 작업의 예약 생성 가능 주체 |
| list_schedules | ListSchedules | filters? | ADMIN 관리 범위 |
| list_my_schedules | ListMySchedules | filters? | TECHNICIAN 본인 예약 |
| list_requested_schedules | ListRequestedSchedules | filters? | 본인 요청 예약 |
| get_schedule | GetSchedule | scheduleId | Java 예약 읽기 정책 |
| get_work_order_schedules | GetWorkOrderSchedules | workOrderId, limit? | ADMIN / 현재 배정 TECHNICIAN |
| get_report_booking_context | GetReportBookingContext | reportId | 본인 신고 소유권 |
| get_report_booking_history | GetReportBookingHistory | reportId, page?, size? | 본인 신고 소유권 |
| get_closed_days | GetClosedDays | year, month, locationId? | 조직·단지·위치 권한 |
| execute_confirmed_booking | CreateSchedule 또는 CancelSchedule | operation 및 아래 command 인자 | 실제 예약 주체 및 최종 확인 증표 |

조회는 `fixops.schedule.v1.ScheduleQueryService`, 변경은 `ScheduleCommandService`. Tool 호출자의 임의 role, org, complex는 인자로 받지 않는다. ID는 양의 int64, 날짜는 YYYY-MM-DD, 시간은 ISO 8601 UTC. UI는 KST로 보여 준다. availability는 업무 기준 날짜이며 예상 소요시간은 서버 작업지시에서 계산(클라이언트 임의 지정 불가). slot_id는 실제 예약 ID가 아니며 기존 availability Tool은 제거한다.

## 2. 조회 입력/출력

### get_available_slots — 원격 코드 확인

입력:

```json
{"workOrderId":42,"date":"2026-12-14"}
```

data는 workOrderId, date, timeZone, durationMinutes, slotIntervalMinutes, checkedAt, slots(각 startAt/endAt), unavailableReason. meta: sourceService=workorder, resourceId="42", checkedAt, visibility, organizationId, complexId, operation=BOOKING_WRITE. 이는 예약 쓰기 권한을 확인하는 **조회**이며 예약 확정이 아니다. slots=[]는 후보 없음. unavailableReason을 확인한다.

### list_schedules / list_my_schedules / list_requested_schedules

filters: locationId, assetId, status, fromAt, toAt, page(기본 0), size(기본 10), sort(기본 startAt,asc); technicianId는 관리자 목록만 허용. 개인 목록에서 다른 기술자 ID 금지. AI 연동안은 size 1..20, 양의 ID 및 명시된 필드만 허용한다. 서버의 더 넓은 파라미터 범위를 AI가 임의로 확장하지 않는다.

```json
{"filters":{"status":"CONFIRMED","fromAt":"2026-12-14T00:00:00Z","toAt":"2026-12-15T00:00:00Z","page":0,"size":10}}
```

Proto 응답: schedules(ScheduleItem 배열), page, size, totalElements, totalPages, checkedAt.

### get_schedule / get_work_order_schedules

```json
{"scheduleId":99}
```

```json
{"workOrderId":42,"limit":20}
```

상세 Proto: schedule, checkedAt. 작업지시 예약 이력 Proto: workOrderId, schedules, count, truncated, checkedAt. AI 연동안은 limit 1..100, 기본 20. ScheduleItem의 계약 필드(Proto camelCase 대응):

- scheduleId, workOrderId, workOrderTitle, organizationId, complexId?, locationId, assetId?, workOrderStatus
- startAt, endAt, status, confirmedAt?, cancelledAt?, completedAt?, createdAt, updatedAt
- canCancel, overdue, delayRisk, requestReason?, cancellationReason?

3-7 확장 Proto 및 Python projection은 technicianName, requestedByName(nullable string, 최대 200자)를 반환한다. 담당자 ID와 요청자 ID는 비노출 유지. 선택적 locationName/assetName은 [3-7 계약](../../docs/workorder-mcp-name-enrichment.md) 참고.

### get_report_booking_context / get_report_booking_history

```json
{"reportId":27}
```

context: reportId, reportStatus, workOrderId?, workOrderTitle?, workOrderStatus?, estimatedDurationMinutes?, technicianName?, bookingOwnerRole?, hasActiveSchedule, activeScheduleId?, canRequestBooking, unavailableReason?, bookingState, displayScheduleId?, displayScheduleStatus?, displayScheduleStartAt?, displayScheduleEndAt?, scheduleHistoryCount, checkedAt.
작업지시 미연결/예약 불가능도 정상 조회 결과일 수 있다. 없는 ID를 추측하지 않는다.

```json
{"reportId":27,"page":0,"size":5}
```

history: reportId, schedules(각 scheduleId/status/startAt/endAt), page, size, totalElements, totalPages, checkedAt. AI 연동안 size 1..20, 기본 5. 신고 ID와 작업지시/예약 ID를 구분한다.

### get_closed_days

```json
{"year":2026,"month":12,"locationId":187}
```

month=1..12. year는 서버 지원 연도 범위 내, locationId 선택. 응답 year, month, calendarReady, lastSuccessAt?, closedDays(각 date/reason/name?), checkedAt. calendarReady=false는 미수집/사용 불가일 수 있으므로 휴일 없음으로 해석하거나 예약 가능이라고 보장하지 않는다.

## 3. 변경 gateway: execute_confirmed_booking — 3-5 적용 코드 확인

LLM에 등록하지 않는 내부 Tool이다. MCP 서버 자체에는 등록되어 있으므로 AI가 전체 Tool을 자동 노출하지 않도록 명시적 조회 allowlist 사용. AI 서버가 실제 사용자 확인 이후 호출한다. 변경은 Java가 서명·업무 인가·멱등성을 최종 검증한다.

| 필드 | 등록 create_schedule | 취소 cancel_schedule |
|---|---|---|
| operation | 필수 "create_schedule" | 필수 "cancel_schedule" |
| confirmationToken | 필수, 1..1024자 | 동일 |
| idempotencyKey | 필수, 1..200자 | 동일 |
| workOrderId | 필수 | 없어야 함 |
| scheduleId | 없어야 함 | 필수 |
| startAt / endAt | 필수, UTC timestamp | 없어야 함 |
| reason | 선택 (최대 1000자) | 필수 (최대 1000자, 공백만 불가) |

예시(실제로 실행 가능한 증표 아님):

```json
{
  "operation":"create_schedule",
  "workOrderId":42,
  "startAt":"2026-12-14T00:00:00Z",
  "endAt":"2026-12-14T01:00:00Z",
  "reason":"방문 점검",
  "idempotencyKey":"<server-generated-key>",
  "confirmationToken":"<server-issued-token>"
}
```

```json
{"operation":"cancel_schedule","scheduleId":99,"reason":"일정 변경","idempotencyKey":"<server-generated-key>","confirmationToken":"<server-issued-token>"}
```

Proto 성공: schedule(ScheduleItem, technicianName/requestedByName 포함), processedAt. 응답 scheduleId/status를 실제 결과로 확인한다. command 실패/timeout 후 자동 재호출 금지. 처리 결과 불명인 경우 최신 예약 목록·상세를 확인한다. 서명/멱등성 세부 계약은 [연동 가이드](../../docs/workorder-mcp-integration.md#4-사용자-최종-확인-및-서명-계약) 참조.

## 4. 실패 처리

기본 MCP 응답: 성공 ok=true/data/meta, 실패 ok=false/error.code/error.retryable. 확장 query의 정확한 봉투는 로컬 3-3에서 확인한다. 오류 code의 신뢰 가능한 allowlist는 공통 grpc_error_mapper 기준. INVALID_ARGUMENT→INVALID_INPUT, UNAUTHENTICATED→UNAUTHENTICATED, PERMISSION_DENIED→ORG_ACCESS_DENIED, NOT_FOUND→RESOURCE_NOT_FOUND, RESOURCE_EXHAUSTED→RATE_LIMITED, UNAVAILABLE→DEPENDENCY_UNAVAILABLE, DEADLINE_EXCEEDED→DEPENDENCY_TIMEOUT, FAILED_PRECONDITION→INVALID_STATE_TRANSITION(상세 코드 trailer 가능), ABORTED→RESOURCE_LOCK_CONFLICT, INTERNAL→INTERNAL_ERROR, UNIMPLEMENTED→DEPENDENCY_UNAVAILABLE. 읽기 retryable와 변경 결과 불명은 서로 다른 의미. 토큰, 원본 오류/트레일러, 내부 후보 ID를 사용자에게 공개하지 않는다.

## 5. 검증 및 확정 항목

- Java 9 query + 2 command RPC, Python booking client/extended 테스트, 3-5 gateway 신규 2개 테스트 및 전체 331개 테스트 통과 로그 확인.
- 원격 3-3 확장 Python 소스 미확인: 로컬 `tools/list`로 9개 조회 Tool 인자/기본값/limit 및 응답 meta 확인, 실제 create/cancel 결과 확인 후 본 계약 최종 승인.
- AI 사용자 확인 UI 및 토큰 발급은 AI 담당자 연동 필요. 세대 계정의 MCP 활성화는 현재 AI 접근 정책 및 Java 권한 검증을 별도 확인한다.


### AI 연동 공통 응답 (기본 조회 Tool)
`search_work_orders`, `get_my_work_orders`, `get_work_order`, `get_available_slots`는 공통 `toolName`, `traceId`를 성공·실패 응답에 포함한다. 성공의 기존 `data`, `meta`는 유지하고, 실패는 기존 `error.code`, `error.retryable`을 보존하여 MCP `ToolError` (`isError=true`)로 반환한다. 그 외 확장 Tool 및 변경 Gateway의 계약과 활성화 정책은 변경하지 않는다.
