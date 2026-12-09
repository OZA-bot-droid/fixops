# Phase 6.6d — 세대 계정 권한 경계 정리

- 기준 브랜치: `feature/single-org-onboarding`
- 기준 커밋: `2b55fe1d2cd6eeb1529f4e8fa37ecb87102c9450`
- 직전 Phase 6.6c-2 CI: SUCCESS (run 48084138296)
- 적용 범위: Gateway, Member, Frontend. DB 스키마, Flyway 이력, 배포 플래그, 다른 서비스의 API는 변경하지 않음.

## 권한 정책

| Account type | Organization kind | Role | Policy |
|---|---|---|---|
| PERSONAL | BUILDING | ADMIN / TECHNICIAN | 활성 조직 및 해당 단지 업무 권한 필수 |
| PERSONAL | BUILDING | USER | 신규 초대·수락·역할 변경 및 시설 접근 차단 |
| PERSONAL | FACTORY | ADMIN / TECHNICIAN / USER | 기존 조직 및 업무 권한 검증 유지 |
| HOUSEHOLD | BUILDING | USER | 활성 입주 버전 및 고정 세대 권한, 기존 서비스별 허용 정책 유지 |
| HOUSEHOLD | FACTORY | any | 허용하지 않음 |

## 주요 변경

1. Gateway Routes에서 `/api/resident-enrollments` 및 하위 경로 제거. Gateway/Member 인증 예외를 제거하고 해당 경로는 denyAll로 차단한다.
2. `InternalAuthorizationController`의 PERSONAL + BUILDING + USER 승인 분기에서 `resident_units` 및 명부 조회를 제거한다. 개인 업무 계정의 기존 업무 권한 검증, 서비스 인증 키, 배정 대상 검증, 세대 인증 플래그는 유지한다.
3. WorkOrder/Booking 화면의 기존 호출 계약을 보존하기 위해 `GET /api/organizations/{id}/complexes/{complexId}/resident-units/mine` 경로를 유지한다. 단, HOUSEHOLD JWT와 현재 `occupancy_version`, 동일한 조직·단지, 활성 세대와 미종료 입주 이력으로만 조회한다. Gateway 및 Member의 기존 세대 접근 허용 목록에는 이 GET 패턴만 추가한다. 기존 JSON 데이터 배열과 `location_id`, `building_no`, `unit_no` 필드는 유지하고 응답에 no-store를 적용한다. 다른 서비스 API 또는 예약·AI 실행 권한을 새롭게 허용하지 않는다.
4. `ComplexService.mine()`은 개인 관리자/기술자의 단지 접근 목록만 반환한다. 세대 계정은 고정된 household scope를 이용한다. 단지 업무 권한 부여·회수 대상에서도 세대 및 개인 USER를 제외한다.
5. `MembershipService`는 공동주택 개인 USER 초대 발급·수락·역할 변경을 거절한다. 공장 USER는 유지한다. 구성원 조회에는 `account_type`을 추가하고, 세대는 관리 권한이 있는 단지로 제한한다.
6. `MemberAdminQueryService`는 `residentUnits` 응답 키를 유지하되 실제 활성 `household_accounts` 및 `household_occupancies`를 조회한다. 명부·세대 감사 기록은 현재 관리 단지로 제한한다. HOUSEHOLD_GENERATE의 감사 대상은 complexId이고 다른 세대 이벤트의 감사 대상은 memberId인 점을 구분한다.
7. 프론트 권한 분기, 초대/역할 변경 선택지, 세대 상세 및 감사 로그를 위 정책에 맞춘다. 명부 등록을 개인 인증으로 취급하지 않는다.

## 검증

- 로컬 검증: Java 21 compiler syntax parsing 15개 파일 오류 0건 (의존성 해석/컴파일 아님), JavaScript/JSX parsing 5개 파일 오류 0건, `householdRolePolicy.test.js` 3/3 PASS.
- Java 신규 단위 테스트 파일 5개 작성. 전체 Gradle compile/test, Vite build, CI 및 DB/브라우저/서비스 연동 실증은 사용자 반영 후 수행해야 한다. 기존 CI workflow 변경 없음.
- 수동 점검: 개인 공동주택 USER와 구 등록 API는 거부; 공장 USER 및 단지 업무 권한이 있는 관리자·기술자는 정상; 세대 본인 위치 조회는 현재 활성 버전과 동일 범위에서만 성공; 타 단지·타 조직·종료 버전·개인 토큰 거절; 세대 초대/역할 변경 제한; 관리자 명부 조회 및 감사 범위 확인.

## 잔여 범위

- Phase 6.6e: `RosterService`, `RosterEntryManagementService`, `MembershipService`, `HouseholdAccountService` 등 레거시 SQL 참조 및 DB 의존성 전수 점검. 기존 Flyway 파일 수정·삭제 없이 새 마이그레이션 검토. `resident_units` 등의 잔여 참조는 아직 제거 대상이다.
- Phase 6.6f: 환경 변수 및 로컬 실행 설정 일원화. `FIXOPS_HOUSEHOLD_AUTH_ENABLED` 기본값은 이번 단계에서 변경하지 않는다.
- Phase 6.7~6.9: 선택적 명부 개인정보 연동, 입주 확인 및 계정 생명주기 통합.
- Phase 7: 취소. 데이터 초기화 및 develop 병합은 수행하지 않는다.
