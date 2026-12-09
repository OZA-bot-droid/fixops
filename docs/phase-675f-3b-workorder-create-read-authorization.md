# Phase 6.7.5f-3b — 작업지시 생성·조회 인가
기준: a53bec90012b908d71e6ed0ed65e743da434787d.

## 내부 계약
`POST /internal/authorization/workorder-operation/check` (workorder 서비스 키 + 사용자 JWT)
입력: organizationId, complexId(공장 null), operation. 기존 Report/Asset/legacy 경로 유지.

| operation | ADMIN 권한 | TECHNICIAN |
|---|---|---|
| WORKORDER_CREATE | WORKORDER_WRITE | 기존 직접 등록/본인 자동 배정 |
| WORKORDER_CREATE_FROM_REPORT | WORKORDER_WRITE + REPORT_MANAGE | 기존 신고 접수/본인 자동 배정 |
| WORKORDER_READ | WORKORDER_READ | 본인 배정된 작업만 (WorkOrder 정책) |
| WORKORDER_ADMIN_READ | WORKORDER_READ | 거부 |

ADMIN 복수 권한은 단일 SQL로 검사한다. TECHNICIAN은 Member DB에서 해당 조직과 정확한 단지 범위를 독립적으로 확인한다. 권한 부족 시 legacy fallback 없음. 응답의 organizationId, complexId, operation, role, accountType, organizationKind, adminKind, 양수 actor/membership ID 검증. 세대 계정은 신규 API 차단. 기존 본인 신고, 기술자 본인 작업 목록, 신고·작업지시 상태 전이와 잠금, 배정·재배정 및 예약 관련 API는 유지한다. 조회 전용 정책을 별도로 도입하여 기존 상태 변경 정책을 의도치 않게 넓히지 않는다.

## 실제 서비스 의존성 및 후속 검증
`BookingOwnerPolicy.resolve()`는 `AssetLocationClient.findLocation()`의 `/api/locations` 요청으로 실제 위치·조직·단지·활성 상태를 검증한다. 따라서 위임 ADMIN 생성에는 현재 LOCATION_READ도 필요하다(별도 Asset 인가, 자동 부여하지 않음). 생성 시 선택적 assetId의 실제 소속/위치 검증은 기존 WorkOrder 코드에 TODO로 남아 있어 f-7 이전 보완 및 통합 검증이 필요하다. 위임 활성화 차단 유지. 기술자에게 기존 권한을 넘어서는 ADMIN 목록/배정/상태 변경 권한을 부여하지 않음. 서비스 간 인가 직후 권한 변경 경쟁 조건은 기존과 동일하며, grant 회수 전파 및 활성화는 후속 단계에서 검증한다.

## 검증
원격 원본 5개 Git blob 일치, 변경 Java 8개 구문 파싱. Gradle/JUnit/HTTP 실제 실행은 CI 또는 로컬에서 수행해야 한다. Flyway/환경변수 변경 없음.
