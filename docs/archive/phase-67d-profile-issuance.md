# Phase 6.7d — 명부 기반 세대 개인정보 연결

기준: `22f43d103567face6014bcfd49a55a3815f0dcf7`, feature/single-org-onboarding. V27 유지.

공실 계정의 POST `/api/organizations/{org}/complexes/{complex}/household-accounts/{member}/activation-code` 요청은 expectedOccupancyVersion(10진 문자열), expectedOccupancyStatus(VACANT), profileSource(ROSTER/NONE)가 필수다. ROSTER는 rosterVersion과 rosterEntryId도 필수다. NONE은 명부 ID 없이 명시적으로 선택한다. 기존 빈 요청은 더 이상 지원하지 않는다. PENDING_ACTIVATION 재발급은 상태와 버전만 전달하고 프로필은 유지한다. ACTIVE는 거부한다.

조직→단지→대상 member→household 잠금, Asset resolve, 상태/버전 검사, 새 occupancy 생성과 PENDING_ACTIVATION 변경, roster scope/version/date/location 재검증 및 잠금, AES-GCM 스냅샷 INSERT, 코드 해시 UPSERT와 감사 로그는 단일 Member DB 트랜잭션이다. 프로필 저장 서비스는 MANDATORY 전파이며 기존 행을 덮어쓰지 않는다. 기존 연락처 암호문은 AES-GCM/HMAC으로 검증 후 서버 내부에서 복호화한다. 성명/연락처는 기존 ROSTER_ENCRYPTION_KEY와 새 무작위 96비트 IV, AAD `household-profile:{member}:{version}:{field}` (field=name/contact)로 각각 암호화한다. 평문/암호문은 응답과 감사 로그에 넣지 않는다. 별도 키 분리는 추후 검토한다. ROSTER 선택은 본인인증/입주 확인과 다르다. NONE은 프로필 행 없음. V27의 입주 종료 Trigger에 의해 프로필 스냅샷이 삭제된다.

UI 공실 발급 버튼은 후보 조회 모달을 열고 단일 자동 선택, 복수 명시 선택, 명부 없거나 명시적으로 건너뛰면 NONE 요청을 보낸다. 요청 실패 후 재조회 전 재발급을 차단한다. 재발급은 기존 프로필을 변경하지 않는다. 직접 입력 및 기존 입주에 명부 연결, 프로필 조회/복호화 API, 입주 확인 상태는 후속 단계. 기존 activation 응답 loginEnabled=false는 이 단계에서 변경하지 않는다.

검증: 원본 6개 파일 Git blob SHA-1 일치 확인; Java 21 구문 검사 7개; JSX 구문 검사 2개; Node 발급 요청 단위 테스트 6건 실행 통과. JUnit 테스트 8건 신규 작성 및 기존 테스트 1개 수정; Gradle 실제 컴파일/JUnit/DB 트랜잭션 롤백/브라우저 빌드 미실행. Mockito 호출 순서 테스트는 실제 DB 롤백 검증이 아니다. 전체 저장소 호출부 전수 검사는 수행하지 않았다. 기존 CI 및 신규 DB 통합 검증 필요. GitHub 직접 변경 없음.
