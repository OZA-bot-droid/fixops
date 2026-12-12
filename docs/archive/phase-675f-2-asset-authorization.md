# Phase 6.7.5f-2 — Asset 업무별 인가

Baseline: `8681ba07da3eb0e80ce3fe220d16e19490a3f2d7` / `feature/single-org-onboarding`.

## 계약

`POST /internal/authorization/asset-operation/check` (Member 내부 전용). 기존 JWT와 asset 서비스 인증키 사용. Body: `{ "organizationId": 20, "complexId": 30, "operation": "ASSET_READ" }`.

- LOCATION_READ, ASSET_READ: ADMIN은 해당 업무 grant, TECHNICIAN은 기존 활성 조직·단지 범위. 개인 인증 계정만 허용.
- LOCATION_WRITE: 위치 생성, 건축물대장 preview/commit.
- LOCATION_STATUS_WRITE: PUT 위치 수정은 status 필수이며 하위 설비 상태 변경 가능하므로 LOCATION_WRITE + ASSET_WRITE 모두 요구 (보수적으로 모든 PUT에 적용).
- ASSET_WRITE: 설비 생성/일괄생성/수정.
- CATEGORY_WRITE: 조직 단위 OWNER만, complexId=null, BUILDING/FACTORY 모두. 기존 카테고리 목록 조회는 ASSET_READ, 기본 카테고리의 기존 멱등 초기화는 유지.
- 공용시설 카테고리 직원 조회는 ASSET_READ로 전환. 기존 PERSONAL USER는 BUILDING 범위의 legacy check에서 거부되었음. 세대의 전용 household-unit 경로 및 USER 신고 옵션/신고 카테고리 경로는 변경하지 않음. 기존 USER 신고 경로의 가용성 문제는 별도 후속 점검.
- 응답은 memberId, membershipId, organizationId, complexId, organizationKind, role, accountType, allowed, operation, ADMIN의 adminKind를 반환. Asset은 정확한 범위/업무/역할/관리자 유형을 검증. 신규 API 실패 시 legacy fallback 금지. 
- 기존 서비스 키, 환경변수, API 외부 요청 형식, 스키마 유지. 서비스 DB 리소스 범위 조회 유지.
- 기존 내부 `/check`, `/permissions/check`, assignment-target 계약은 그대로 유지. 위임 ADMIN 활성화 차단 유지.

## 검증 및 잔여

원본 5개 Git blob 일치 검증, Java 21 구문 검사, 신규 JUnit 10개 작성. Gradle/실제 HTTP/DB E2E 미실행. 권한 회수와 외부 서비스 트랜잭션 사이의 경쟁 조건은 Phase 6.7.5l/m에서 검증. Member와 Asset을 함께 배포해야 함. 신규 API 오류는 fail closed.
