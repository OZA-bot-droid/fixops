# Phase 6.7h — 개인정보 기능 정합성 검증
기준 986dfa14097fedc9a72b816402ab4ac72c779d47 (6.7g CI success). V1~V27 유지. 기존 마이그레이션 수정 없음.

## API 계약
- GET `/api/organizations/{org}/complexes/{complex}/household-accounts/{member}/roster-candidates`: 관리자 단지 범위, 활성 명부 후보, 성명 및 마스킹 연락처. NONE/SINGLE/MULTIPLE. 입주 버전 및 명부 버전 문자열. 명부는 본인인증이 아님.
- POST 동일 세대 `/activation-code`: VACANT에서 expectedOccupancyVersion/Status, profileSource=NONE/MANUAL/ROSTER. ROSTER에 rosterVersion/rosterEntryId, MANUAL에 manualName/manualContact(최소 1개). PENDING_ACTIVATION 재발급은 예상 상태/버전만, 기존 프로필 유지. ACTIVE 차단. 발급 및 프로필 저장 단일 트랜잭션.
- POST 동일 세대 `/profile/roster`: 현재 PENDING_ACTIVATION/ACTIVE, expectedOccupancyVersion/Status, expectedProfileSource=NONE/MANUAL, rosterVersion/rosterEntryId, confirmReplaceManual. MANUAL 교체 명시 확인. ROSTER 재연결은 6.9.
- GET 동일 세대 `/profile?occupancyVersion=2`: 현재 열린 입주와 ADMIN 단지 범위. 개인정보 응답에는 source, maskedName, maskedContact만(ID/버전 포함), no-store. 성공 감사 기록 필수. Controller에서 개인 JWT 및 양수 ID 검증을 추가.
- 오류: INVALID_INPUT 400, ORG_ACCESS_DENIED 403, INVALID_STATE_TRANSITION 409, RATE_LIMITED 429, DEPENDENCY_UNAVAILABLE/SESSION_STORE_UNAVAILABLE 503. 기존 공통 오류 계약 유지.

## 검증
- 기존 workflow의 Java/AI/MCP 검증 유지. 프론트엔드 npm ci 이후 명시된 5개 Node 테스트 파일 실행. 신규 member-schema job은 격리 PostgreSQL 16 컨테이너에 V1~최신 SQL 적용 및 fixture 실행. 운영 Compose, 공용 DB, 실제 `.env`에 접근하지 않음. 10분 timeout; 기존 runner의 Docker 및 이미지 pull 필요.
- 정적 검사 최소 버전 V27, 이후 연속 버전 허용. SQL에 MANUAL→ROSTER 전환, SQL 서브트랜잭션 롤백, 불변 생성일, ROSTER 필수 필드, 원본 명부 보존, 다음 입주 정보 격리 검증 추가.
- Java 조회 Service/Controller 테스트 15개: 현재 열린 입주 및 버전, 범위 위임, 마스킹, 감사 실패, 암호문 오류, rate limit, JWT 유형, 캐시. Mock 테스트는 실제 HTTP 보안 필터/DB 통합을 대체하지 않음.
- SQL 롤백 fixture는 PostgreSQL 서브트랜잭션 검증이지 Spring 발급 트랜잭션 또는 실제 동시 요청 검증은 아님.

## 남은 검증 및 운영 보안
- 실제 PostgreSQL/Gradle/전체 Vite 실행은 작업 환경에서 미실행. 새 CI 결과 확인 필수. 신규 member-schema job 첫 실행 실패 시 원인 확인 후 수정. CI 성공만으로 전체 서비스 동시성 검증 완료 아님.
- 별도 암호화 키/회전, 실패 감사, 입주 버전별 감사 메타데이터 및 전체 JWT/AI/MCP/업무 서비스 노출 경로 점검은 6.7.5l/m 또는 배포 단계에서 보강. 원본 명부 성명은 승인된 후보 조회 시 평문 제공하는 기존 정책 유지. 신규 조회 API만 마스킹 보장.
- 6.7.5a~m 모두 필수. 다음 문서 참조. 6.8 입주 확인, 6.9 생명주기, 8 통합/배포 순서. 7 취소.
