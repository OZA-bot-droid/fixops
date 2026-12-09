# Phase 6.7.5a — 조직 대표 관리자 모델
기준 `422a8b48407e16af5f7c23fe7e24fd9e5cfb1522`, `feature/single-org-onboarding`.

## 모델 및 적용 계약
- 기존 Role `ADMIN`, `TECHNICIAN`, `USER`, 전역 `PLATFORM_ADMIN`을 유지한다. OWNER는 새 JWT Role이 아니다.
- `organization_admin_owners`: organization_id PK, owner_member_id, owner_role=ADMIN, owner_status=ACTIVE, assigned_at. 복합 FK로 동일 조직 활성 ADMIN 소속을 강제한다. 최초 승인 시 신청자의 활성 ADMIN 소속 INSERT/UPDATE가 owner를 생성한다. JPA flush 순서와 무관하게 활성 조직은 커밋 시 owner를 필요로 한다.
- `organization_admin_authorities` 내부 view는 ADMIN 소속을 OWNER/DELEGATED로 구분한다. 이 단계에는 활성 DELEGATED가 존재할 수 없다. 미활성 소속은 권한이 아니다.
- V28은 새 DB 기준. 기존 ACTIVE 조직 또는 활성 ADMIN 소속이 있으면 명시적으로 실패한다. 임의 대표 선정/기존 데이터 이관 없음. 기존 V1~V27은 수정하지 않는다. 사용자가 예정한 fresh reset 이후 적용하며, 이 파일 자체는 데이터를 삭제하지 않는다.
- 대표 관리자 신규 지정은 최초 조직 승인 경로만 허용. DB FK와 trigger로 강등/비활성화/삭제/일반 역할 변경에 의한 이전 차단. `MembershipService.changeRole`의 신규 ADMIN 승격은 409로 차단. 기존 ADMIN의 동일 역할 요청은 기존 no-op 유지. 기존 초대 role 허용 목록 변경 없음.
- `OrganizationAdminPolicy.requireOwner`는 향후 위임 관리 API에서 조직 잠금 후 호출할 live DB 검증 함수. 기존 권한 없는 접근을 열지 않는다. 현재 사용되는 isOwner는 대표 소속 보호용. 플랫폼 관리자는 대표 ADMIN으로 등록되지 않는다.

## 이후 적용 순서
6.7.5b ADMIN 초대/수락 준비는 비활성 스테이징(권한 없는 상태)으로 진행. 6.7.5c 담당 단지 범위, 6.7.5d 권한 묶음, 6.7.5e~g 서비스별 실제 인가 및 AI/MCP/gRPC, 6.7.5h 이전·권한 보호, 6.7.5i~k UI/메뉴/업무 통계, 6.7.5l 회수·감사·권한 전파, 6.7.5m 통합 검증까지 필수. 기존 `ComplexService`의 신규 단지 승인 시 모든 활성 ADMIN에게 접근을 부여하는 SQL도 위임 활성화 전에 owner-only 및 지정 범위 부여 방식으로 변경해야 한다. ADMIN 권한이 완성되기 전에는 V28의 DB guard를 제거하지 않는다. 대표 이전 기능은 아직 미구현.

## 검증
기존 CI 10개 job 성공 확인. 원본 Git blob 검증, Java 구문 검사, Python 구문 검사 및 ZIP 무결성 확인. 신규 JUnit 및 PostgreSQL 테스트는 기존 GitHub CI에서 실행해야 한다. 실제 DB/Gradle 실행은 이 작업 환경에서 불가. 기존 API·UI의 역할 선택 문구는 6.7.5i 전까지 기존 상태이며 현재 기술자 승격 시 서버가 409를 반환한다.
