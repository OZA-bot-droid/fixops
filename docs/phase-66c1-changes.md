# Phase 6.6c-1 — 공통 명부 관리 진입 경로 분리

기준 커밋: `aa0f0f41afe913aa7090f691843f9db8af600463`.

## 변경 파일

| 파일 | 변경 |
|---|---|
| ManualRosterService.java | 신규. 명부 수동 등록을 독립 서비스로 구현. 조직 → 단지 → 명부 잠금 순서, 동·호수 검증, 연락처 암호화 및 HMAC, 중복 방지, 명부 버전 및 감사 로그 유지. |
| ManualRosterController.java | 수정. POST는 독립 서비스 호출. GET 및 PATCH move-out을 명부 전용 경로로 제공. |
| ResidentExitPanel.jsx | 수정. 명부 조회 및 퇴거 요청을 새 경로로 변경. 기존 UI 및 오류 처리 유지. |
| ManualRosterServiceTest.java | 신규. 잘못된 ID, 비관리자 거부, 암호화 명부 등록 및 권한 미부여 검증. |

## API

| 메서드 | Gateway 경로 | 설명 |
|---|---|---|
| POST | `/api/complexes/{complexId}/roster-entries` | 기존 요청/응답 계약 유지 |
| GET | `/api/complexes/{complexId}/roster-entries?organizationId=...&page=0&size=20&q=...` | 활성 명부 조회, 불필요한 회원 ID 응답 제외 |
| PATCH | `/api/complexes/{complexId}/roster-entries/{id}/move-out` | `organizationId`, `expectedConnectionId`(nullable), `confirmed` 요청, MOVE_OUT 고정 |

기존 인증 및 관리자 범위 검증 유지. GET/PATCH의 기존 rate-limit bucket을 공유하며 응답은 no-store. 새 경로는 Gateway `/api/complexes/**`에서 처리.

## 단계적 분리의 경계

기존 `ResidentEnrollmentService.registerManual()`은 호출 경로에서 제거되었으나 레거시 서비스 전체를 다음 단계에서 폐기하므로 이번에는 해당 파일을 덮어쓰지 않는다. 중복된 구현은 임시 상태이며 다음 단계에서 제거해야 한다. 명부 조회·퇴거의 새 컨트롤러는 기존 `ResidentExitService`를 재사용한다. 레거시 권한·인증 폐기와 트랜잭션을 그대로 보존하기 위한 조치이며, SQL 수준의 완전한 분리는 아직 수행하지 않았다. 기존 `ResidentExitController`도 이번 단계에서 유지한다. 다음 단계에서 전용 명부 서비스로 이동하고 레거시 의존성을 제거해야 한다. 기존 DB 및 기존 계정은 실제 삭제하지 않는다.

명부는 개인정보 등록 수단이며 개인 본인인증이나 세대 계정 활성화의 근거가 아니다. 명부 자동 연결, 입주 확인 및 세대 생명주기 연동은 Phase 6.7~6.9 범위. Phase 7 취소.
