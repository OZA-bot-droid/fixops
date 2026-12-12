# Phase 6.7g — 개인정보 보호 및 조회
기준 ed272ab751070739377017d80513d65f73ea69a6. V27 유지.
GET /api/organizations/{org}/complexes/{complex}/household-accounts/{member}/profile?occupancyVersion=2
현재 ADMIN 단지 권한, 활성 소속, 열린 현재 입주만 허용. 조직→단지→세대/입주 잠금. 예상 버전 불일치 409. 개인정보 조회 30회/60초, no-store, 성공 감사 HOUSEHOLD_PROFILE_READ. 감사 기록 실패 시 응답 중단. 이름은 전부 ***, 연락처 끝 4자리만. 미입력 null. 평문/암호문/명부 ID 미반환. 후보 선택 API의 성명은 기존 권한 정책 유지. 조회 버튼은 등록된 프로필에만 표시.
기존 v1 AES-GCM + AAD 유지. 기존 ROSTER_ENCRYPTION_KEY는 명부와 프로필 공용이므로 유출 범위가 넓다. 운영 시 시크릿 접근 최소화, 로그/백업 접근 제한, 키 백업 및 복구 검증 필요. 키를 단순 교체하면 기존 암호문 복호화 불가. 전용 키 및 키 ID/재암호화 절차는 별도 배포 보안 작업으로 남는다. 이번 변경은 키 분리 또는 자동 회전을 구현하지 않는다.
Phase 6.7.5에서 PROFILE_READ/WRITE, ROSTER_READ/WRITE 등 세분화된 권한을 실제 Member 및 업무 서비스에 적용해야 한다. 현재는 별도 조회 서비스 진입점만 추가했으며 세부 권한이 구현된 것은 아니다. JWT/AI/MCP/업무 서비스에 새 개인정보 필드를 추가하지 않았다. 전체 기존 노출 경로 전수 감사 및 실패 감사 이벤트는 후속 검증 대상. 성공 감사 로그는 기존 스키마를 사용하므로 입주 버전 별도 기록은 향후 보강.
