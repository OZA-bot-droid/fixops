# Phase 6.6f — 세대 인증 기본화

기준: `feature/single-org-onboarding`, `589d2ba6a6cb70f74b528e4c88beae9d50ee78ec`.

- `FIXOPS_HOUSEHOLD_AUTH_ENABLED`를 Gateway/Member 실행 코드, `.env.example`, `compose.yml`에서 제거한다.
- 개인 이메일 인증과 세대 ID 인증을 기본 지원한다. 활성화되지 않은 계정의 로그인 제한, 현재 입주 버전, Redis 세션, JWT 검증 및 API 허용 목록은 유지한다.
- Refresh는 저장된 세션의 입주 버전 유무에 따라 분기한다. 개인 경로는 세대 세션을 거부한다. 기존 토큰 회전, 재사용 탐지, SID 일치 검사, 세대 퇴거에 따른 세션 회수 정책은 보존한다.
- Asset/WorkOrder의 기존 세대 허용 범위를 유지한다. AI/MCP/Inventory의 접근 범위를 확대하지 않는다. AI 관련 미도달 권한 분기는 이번 단계에서 변경하지 않는다.
- 세대 계정 관리 UI의 별도 설정 안내를 활성화 코드 안내로 변경한다.
- Gateway 기본 허용 및 차단, Member Redis/입주 버전 검증, 세대 로그인/Refresh 회귀 테스트 13건(3개 파일)을 추가한다.
- DB/Flyway, 실제 .env, 기존 CI workflow, 메시징 설정 및 dev.py는 변경하지 않는다.

## 검증 범위

기준 원격 소스를 바탕으로 변경 파일 전체를 작성했다. Java 21 문법 분석 및 Compose YAML 구문 검사를 완료했다. 의존성을 포함한 Gradle 컴파일, JUnit, 실제 Docker/PostgreSQL/Redis 실행은 이 환경에서 수행하지 않았다. 전체 저장소의 플래그 참조 전수 검사 및 신규 CI는 적용 후 확인한다.

## 후속

Phase 6.6g에서 잔여 참조 및 최신 문서 정리. 이전 단계에서 정리한 Flyway 재구성 때문에 전체 초기화는 계획된 통합 검증 시점에 실행한다. 외부 볼륨/bind mount는 down -v로 제거되지 않는다. 실제 .env에서 기존 플래그 한 줄만 제거하고 다른 설정은 유지한다.
