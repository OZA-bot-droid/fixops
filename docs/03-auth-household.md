# 인증·조직·세대 정책

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

PERSONAL은 개인 이메일 인증 계정, HOUSEHOLD는 세대 위치에 귀속된 로그인 계정이다. 단일 활성 조직 정책을 적용한다. 공개 가입의 이용 목적은 라우팅 힌트이지 권한 부여가 아니다. 플랫폼 관리자는 조직 심사 담당이며 주민 업무 데이터 자동 접근 권한이 없다.

세대 계정은 관리자 생성 → 활성화 코드 → 로그인 → 거주 프로필 관리 → 퇴거/초기화 및 기존 세션 차단 순서로 관리한다. 명부 없이도 생성 가능하며 대표자 연결은 선택적이다. 명부는 공적 거주 증명 또는 이메일 인증을 대체하지 않는다. 이전 입주 차수 데이터는 새 입주자에게 노출하지 않는다.

폐기: 개인 입주민 등록/심사/직접 등록 API, 기존 등록 코드 가입, 기존 연결에 의한 권한 부여. `/resident-enrollments` denyAll은 의도된 보호. `/resident-units/mine`은 유지. 공통 이메일·휴대전화 인증, 계정 복구, 명부 관리 유지.

V40 배치는 요청 접수와 실제 실행을 분리한다. 작업 상태 PENDING/RUNNING/COMPLETED/PARTIALLY_COMPLETED/FAILED/CANCELLED; 항목 상태 PENDING/CREATED/SKIPPED/FAILED/CANCELLED. 중복 생성 방지, 진행 조회, 실패 재시도 및 취소 권한을 검증한다. 1,000건 성능은 측정 전 보장하지 않는다.

근거: [Phase 6.6g](https://github.com/OZA-bot-droid/fixops/blob/develop/docs/phase-66g-fresh-install.md), V19–V27 및 V40.
