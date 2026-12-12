# Report MCP Tool 계약

상태: 3-4 구현 및 로컬 회귀 테스트 완료. AI Service 연동은 별도 담당.
기준: `mcp-server/app/tools/workorder_read.py`, `app/clients/workorder_read_client.py`, `app/schemas/workorder_read.py`, WorkOrder의 `ReportController` 및 `ReportService`. 공통 규칙은 [AI 연동 가이드](../../docs/workorder-mcp-integration.md) 참조.

## 1. Tool 목록 (4개)

| Tool | 인자 | 원본 REST (서비스 내부) | 업무 권한 |
|---|---|---|---|
| `list_reports` | `filters?` | GET /work-orders/report | ADMIN 관리 범위; TECHNICIAN 접수 가능한 신고 |
| `list_my_reports` | `filters?` | GET /work-orders/report/my | 본인 신고 및 현재 접근 범위 |
| `get_report` | `reportId` | GET /work-orders/report/{reportId} | ADMIN 관리 범위; TECHNICIAN 미접수(REPORTED, 작업지시 미연결)만 |
| `get_my_report` | `reportId` | GET /work-orders/report/my/{reportId} | 신고 소유자 및 현재 접근 범위 |

모든 Tool은 조회 전용이다. 신고 등록/수정/취소/반려는 제공하지 않는다. 목록은 조직·단지 범위를 위임 컨텍스트로 전달하고, 상세는 저장된 신고에 대한 Java 인가 이후 응답 범위를 비교한다. 역할명만으로 권한이 확정되지 않는다. 기술자 목록은 REPORTED만 반환하므로 다른 상태를 명시하면 결과가 거부될 수 있다.

## 2. 입력

목록 Tool 공통 `filters` (생략 가능, 기본값 {}):

| 필드 | 형식 | 기본/제약 |
|---|---|---|
| locationId | integer/null | 선택, 1..9223372036854775807 |
| title | string | 빈 문자열, 최대 200자 |
| status | string/null | REPORTED / ASSIGNED / IN_PROGRESS / COMPLETED / REJECTED / CANCELLED |
| page | integer | 0, 0..2147483647 |
| size | integer | 10, 1..20 |

상세 Tool: `reportId` 필수, 양의 int64. 불리언·문자열 ID 및 정의되지 않은 필드는 허용하지 않는다. 인증용 ID/JWT/role은 인자로 받지 않는다.

```json
{"filters":{"title":"승강기","status":"REPORTED","page":0,"size":5}}
```

```json
{"reportId":27}
```

## 3. 성공 응답

```json
{
  "ok": true,
  "data": {
    "id": 27,
    "organizationId": 1,
    "complexId": 3,
    "locationId": 187,
    "title": "승강기 이상",
    "reportedByName": "신고자",
    "reviewedByName": null,
    "status": "REPORTED",
    "createdAt": "2026-12-12T01:00:00Z",
    "updatedAt": "2026-12-12T01:00:00Z",
    "workOrderId": null,
    "workOrderTitle": null
  },
  "meta": {
    "sourceService": "workorder",
    "visibility": "complex",
    "checkedAt": "2026-12-12T02:00:00Z",
    "resourceType": "report",
    "organizationId": 1,
    "complexId": 3,
    "resourceId": "27"
  }
}
```

목록 `data`는 `items`(위 신고 객체 배열), `count`(현재 페이지 건수), `page`, `size`, `totalElements`, `totalPages`, `truncated`(뒤 페이지 존재 여부). 목록 메타는 `resourceIds` 문자열 배열을 사용한다. 공장 범위는 complexId=null/visibility=organization. 빈 결과는 items=[] 및 count=0이며 오류가 아니다. 제목은 비공백 최대 200자, 날짜는 시간대 포함 ISO 8601. 연결 작업지시 ID/제목은 선택/nullable.

신고자/검토자 표시 이름 reportedByName, reviewedByName은 권한 검증된 nullable string(최대 200자)으로 반환한다. Java 원본의 신고자/검토자 ID, 설명·반려 사유, 예약 요약, 사진 등은 MCP 응답에 포함하지 않는다. 선택적 위치 이름은 [3-7 계약](../../docs/workorder-mcp-name-enrichment.md) 참고. 예약은 별도 Booking Tool 사용. `resourceType=report`이므로 reportId를 workOrderId로 취급하지 않는다.

## 4. 실패 및 보호

```json
{"ok":false,"error":{"code":"ORG_ACCESS_DENIED","retryable":false}}
```

잘못된 입력 INVALID_INPUT, 인증 실패 UNAUTHENTICATED, 권한 부족 ORG_ACCESS_DENIED, 없음 RESOURCE_NOT_FOUND, 제한 RATE_LIMITED, 서비스/응답 이상 DEPENDENCY_UNAVAILABLE. REST 429 및 500/502/503/504·연결 오류는 retryable 가능, 잘못된 응답은 false. 원본 오류 메시지/인증정보 비노출. 권한 거절 뒤 다른 경로로 fallback 금지. 최대 REST 응답 2 MiB; 페이지 수/범위/중복 ID 검사. 본인 소유권은 Java에서 검증하며 MCP는 JWT를 해석하여 사용자 ID를 추정하지 않는다.

## 5. 검증

`tests/test_workorder_read_client.py`, `tests/test_workorder_read_tools.py` 포함 331개 회귀 테스트 통과(2026-12-13 KST). 실제 AI/Member/WorkOrder 종단 간 연동은 별도 검증.
