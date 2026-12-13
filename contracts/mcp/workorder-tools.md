# WorkOrder MCP Tool 계약

상태: 기존 WorkOrder Tool 3개 + 3-4 신규 4개. AI 연동은 별도 담당.
기준: `app/tools/workorder.py`, 3-4 `app/tools/workorder_read.py`, `app/clients/workorder_read_client.py`, `app/schemas/workorder_read.py` (mcp-server 기준), Java `WorkOrderController`.
[공통 규칙](../../docs/workorder-mcp-integration.md) · [신고](report-tools.md) · [Booking](booking-tools.md).

## 1. Tool 목록 (7개)

| Tool | 인자 | 원본 REST (서비스 내부) | 권한 |
|---|---|---|---|
| search_work_orders | title?, status?, priority?, assetId?, limit? | GET /work-orders | ADMIN 관리 범위 |
| get_my_work_orders | 위와 동일 | GET /work-orders/my | TECHNICIAN 현재 본인 배정 |
| get_work_order | workOrderId | GET /work-orders/{id} | ADMIN 또는 현재 배정 TECHNICIAN |
| list_work_orders | filters? | GET /work-orders | ADMIN 관리 범위 |
| list_my_work_orders | filters? | GET /work-orders/my | TECHNICIAN 현재 본인 배정 |
| get_work_order_status_history | workOrderId, limit? | GET /work-orders/{id}/history | 현재 읽기 권한 |
| get_work_order_assignment_history | workOrderId, limit? | GET /work-orders/{id}/assignment-history | ADMIN 배정 이력 권한 |

모든 Tool은 조회 전용. 작업지시 등록/배정/상태 변경은 MCP에서 제공하지 않는다. 예약 이력은 별도 Booking gRPC Tool. Java/Member의 현재 인가가 최종 결정한다.

## 2. 입력

공통: ID는 엄격한 양의 int64. status=REPORTED/ASSIGNED/IN_PROGRESS/COMPLETED/REJECTED/CANCELLED. priority=LOW/MEDIUM/HIGH/URGENT. 사용자 권한은 위임 context에서 제공한다.

- 기존 검색 Tool 2개: title(기본 "", 최대 100자), status/priority/assetId(선택), limit(기본 10, 1..50). 첫 페이지만 반환.
- 신규 목록 Tool 2개: `filters` 객체에 locationId, title(기본 "", 최대 200자), status, assetId, priority, page(기본 0, 0..2147483647), size(기본 10, 1..20). 관리자 목록만 assignedTo 양의 int64 허용. 나머지 필드는 선택이며 null 허용인 필드는 생략 가능.
- 상세: workOrderId 필수.
- 이력: workOrderId 필수, limit 기본 20(1..50). REST 이력 자체는 비페이지 방식이며 MCP가 최신순(createdAt, id 내림차순) 정렬·제한한다.

```json
{"filters":{"priority":"HIGH","page":0,"size":10}}
```

```json
{"workOrderId":42,"limit":20}
```

## 3. 성공 데이터 및 메타데이터

작업지시 공통 record 예:

```json
{
  "id":42,"organizationId":1,"complexId":3,"locationId":187,
  "assetId":null,"title":"승강기 점검","status":"ASSIGNED","priority":"HIGH",
  "reportedByName":"등록자","assignedToName":"담당 기술자",
  "createdAt":"2026-12-12T01:00:00Z","updatedAt":"2026-12-12T02:00:00Z"
}
```

| Tool 유형 | data 필드 |
|---|---|
| 상세 | 위 record 직접 반환 |
| 기존 검색 | items(record 배열), count, truncated |
| 신규 목록 | items, count, page, size, totalElements, totalPages, truncated |
| 상태 이력 | workOrderId, items, count, totalElements, truncated |
| 배정 이력 | 위와 동일, items 구조만 다름 |

기존 검색의 truncated는 첫 페이지 뒤 데이터 존재, 신규 목록은 다음 페이지 존재, 이력은 limit 초과 의미.

상태 이력 item: id, workOrderId, fromStatus(nullable), toStatus, changedByName(nullable), createdAt.
배정 이력 item: id, workOrderId, fromTechnicianId(nullable), toTechnicianId(nullable), fromTechnicianName(nullable), toTechnicianName(nullable), changedByName(nullable), createdAt.
이력은 부모 작업지시를 조회 전후에 재확인하며 결과의 workOrderId 일치/중복 여부를 검증한다. 이 재조회는 분산 환경의 권한 변경 경합을 줄이지만 완전히 제거하지는 못한다.

```json
{
  "ok": true,
  "data": {
    "workOrderId":42,
    "items":[{"id":7,"workOrderId":42,"fromStatus":"REPORTED","toStatus":"ASSIGNED","changedByName":"변경자","createdAt":"2026-12-12T02:00:00Z"}],
    "count":1,"totalElements":1,"truncated":false
  },
  "meta":{"sourceService":"workorder","visibility":"complex","checkedAt":"2026-12-12T02:01:00Z","resourceType":"workOrder","organizationId":1,"complexId":3,"resourceId":"42"}
}
```

신규 목록은 resourceIds 배열, 이력 resourceId는 부모 작업지시 ID 문자열. 기존 3개 Tool은 sourceService, checkedAt, visibility, resourceId/resourceIds를 사용하며 신규 meta 필드가 없을 수 있다. 기존/신규를 동일 스키마라고 가정하지 않는다.

일반 record에서 담당자·신고자 ID, description, 연관 작업지시, bookingSummary, 이미지 등 제외. 배정 이력의 from/to technician ID는 계약상 예외이며 changedBy는 제외. 표시 이름 reportedByName, assignedToName 및 이력의 이름 필드는 nullable string(최대 200자). 이름을 ID로 추정하지 않는다. 선택적 locationName/assetName은 [3-7 계약](../../docs/workorder-mcp-name-enrichment.md) 참고.

## 4. 오류/권한

[공통 오류 및 인증](../../docs/workorder-mcp-integration.md) 참조. 신규 REST adapter는 400/401/403/404/429 및 하위 서비스 장애를 매핑. 기존 adapter는 401/403을 ORG_ACCESS_DENIED로 처리할 수 있다. 응답 범위/ID 불일치 또는 기대하지 않은 status는 DEPENDENCY_UNAVAILABLE로 처리. 다른 역할용 URL로 fallback하지 않는다. 사용자 요청이나 과거 대화에 나온 ID라고 해서 권한 있는 ID로 간주하지 않는다.

## 5. 검증

기존 `test_workorder_tool.py`, `test_workorder_client.py`, 신규 `test_workorder_read_client.py`, `test_workorder_read_tools.py` 회귀 통과. AI 연동 후 현재 권한 재검증/과거 답변 마스킹은 AI 담당 범위.


### AI 연동 공통 응답 (기본 조회 Tool)
`search_work_orders`, `get_my_work_orders`, `get_work_order`, `get_available_slots`는 공통 `toolName`, `traceId`를 성공·실패 응답에 포함한다. 성공의 기존 `data`, `meta`는 유지하고, 실패는 기존 `error.code`, `error.retryable`을 보존하여 MCP `ToolError` (`isError=true`)로 반환한다. 그 외 확장 Tool 및 변경 Gateway의 계약과 활성화 정책은 변경하지 않는다.
