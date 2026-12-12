# API 및 오류 계약 v2.0

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

외부 Gateway prefix는 `/api`, 아래 Controller 경로는 서비스 내부 선언이다. 실제 외부 매핑은 Gateway 설정과 교차 검증한다. 공통 성공/실패 envelope, HTTP 상태, UTC ISO8601, traceId 및 비밀정보 비노출 정책을 유지한다. 인증 실패(401), 권한 거절(403 또는 존재 보호 404), 충돌(409), 의존성 실패 및 타임아웃을 구분한다. 오류 코드 전체 목록은 실제 enum/예외 핸들러에서 추출 후 확정한다.

### 세대 일괄 계정 API (HouseholdBatchController 확인)
기본 경로 `/organizations/{org}/complexes/{complex}/household-accounts/batch`

| Method | 상대 경로 | 요청/결과 |
|---|---|---|
| POST | /preview | 대상 미리보기 |
| POST | 기본 경로 | `{requestKey: UUID}`, 202 Accepted |
| GET | 기본 경로 | 최신 작업 |
| GET | /{id} | UUID 작업 조회 |
| GET | /{id}/items | status=ALL, page=0, size=50 기본 |
| POST | /{id}/cancel | 취소 |
| POST | /{id}/retry | 재시도 |

모든 API는 인증 actor를 token에서 추출하고 service에 전달한다. 응답 Cache-Control no-store. 실제 허용 범위/페이지 상한은 service 및 테스트 검증 필요.

### 내부 인가 API (Controller 확인)
Member `/internal/authorization` 아래 POST: `/check`, `/permissions/check`, `/ai-document/check`, `/asset-operation/check`, `/inventory-operation/check`, `/report-operation/check`, `/workorder-operation/check`, `/assignment-target`, `/assignment-operation/check`, `/booking-operation/check`, `/member-names`.

WorkOrder POST `/internal/work-orders/read-check`, `/internal/work-orders/booking-availability-check`: organizationId, complexId, workOrderIds 스코프. 외부 Gateway 공개 금지 및 호출자 인증 검증 필요.

기존 04 v1.1의 미변경 API 계약은 참고하되 폐기된 주민 가입 경로는 적용하지 않는다. 전 Controller/DTO 자동 생성 목록은 로컬 인벤토리 스크립트 결과를 이용해 보완한다.
