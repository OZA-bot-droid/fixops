# 세대 계정 인증 모델 — Phase 3 기반

- Flyway V1~V21 변경 없음. V22 신규 적용.
- PERSONAL: 기존 이메일 로그인과 이메일 인증 및 비밀번호 재설정 유지.
- HOUSEHOLD: 이메일 없음, email_verified=false, platform_admin=false. 별도 소문자 hh- 접두사 login_id, USER 소속, Asset UNIT location_id 논리 참조.
- household_accounts: 한 위치당 한 계정, 조직·단지·위치 및 입주 차수 관리.
- household_occupancies: 입주 차수별 기간 이력. 활성 기간 중복 방지.
- 이번 단계는 모델 및 인증 응답 계약 기반만 반영. 정상 로그인/refresh 세션 발급은 HOUSEHOLD에 대해 의도적으로 차단한다.
- 후속 단계에서 관리자 일괄 발급, 활성화 코드 해시/만료/소비, UNIT 및 관리권 확인, 강제 초기화, JWT/Redis 회수, WorkOrder/AI 등 개인정보 차수별 접근 격리, 단지 권한 및 프로필 UI, 로그인 요청 계약 변경을 구현한다. 해당 검증 전 세대 로그인 활성화 금지.
- 실제 신규 DB 마이그레이션 및 전 서비스 통합 테스트 필요. 기존 데이터 자동 삭제 없음.
