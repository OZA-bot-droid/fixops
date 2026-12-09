# Phase 6.7f — 발급 이후 명부 연결
기준: 2862df742b2f8c62942e110563a636cbbc1fc0ed. V27 유지.
POST /api/organizations/{org}/complexes/{complex}/household-accounts/{member}/profile/roster
요청: expectedOccupancyVersion, expectedOccupancyStatus, expectedProfileSource, rosterVersion, rosterEntryId, confirmReplaceManual.
현재 PENDING_ACTIVATION/ACTIVE 입주만 가능. NONE→ROSTER 또는 명시적 확인 MANUAL→ROSTER만 허용. ROSTER 재연결은 6.9. 관리자 scope 및 조직→단지→member→household→occupancy 잠금, 현재 상태/버전/출처/Asset 위치/명부 버전 및 후보 검증. 기존 코드의 암호화/HMAC/V27 trigger 재사용. 직접 입력값은 전환 시 교체, created_by/at 보존. 원본 명부, JWT, 비밀번호, 활성화 코드는 변경하지 않음. 감사 로그에 PII 없음. 10회/60초, no-store. 목록에는 profile_source만 추가. 이전 암호문 표시 및 개인정보 열람은 6.7g. 실제 DB/Gradle/Vite 통합은 미실행.

## 필수 로드맵 변경
6.7g → 6.7h → 6.7.5 → 6.8 → 6.9 → 8 (7 취소).
6.7.5a 대표/일반 관리자 모델; b ADMIN 초대/수락; c 단지 지정; d 업무 권한 묶음; e Member 인가; f Asset/WorkOrder/Inventory 인가; g AI/MCP/gRPC 인가; h 대표 이전 및 초대/강등/삭제 보호; i 관리 UI; j 메뉴/라우팅/버튼 접근; k 관리자별 실적/통계; l 세션 회수/감사/권한 전파; m 통합 검증. 전부 필수이며 화면 숨김만으로 인가를 대체하지 않는다. 현재 작업에 관리자 기능은 포함하지 않는다.
