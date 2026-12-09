# Phase 6.7.5c: 관리자 초대 범위 준비
기준 9cb9f53f2392c7af8f52b9ac49cfdd50c01a48ab. V30. 공동주택 ADMIN 초대는 1~100개 활성·검증된 담당 단지를 지정해야 한다. 공장은 빈 목록. 기존 직원·기술자 초대는 빈 목록만 허용. V28 신규 ADMIN 활성화 차단 유지. 실제 권한 부여 및 업무 권한은 6.7.5d~m에서 진행.

- POST `/api/organizations/{id}/invitations`: ADMIN 요청에 `complexIds` (양의 정수 배열) 추가. 예: `{"email":"admin@example.invalid","role":"ADMIN","complexIds":[10,20]}`. API는 JSON 정수 Long을 사용하며 JS에서 안전 정수 한계를 넘는 ID는 이후 UI에서 문자열 변환 처리 필요.
- GET `/api/organizations/{id}/admin-invitations/{invitation}/scope`: `id`, `scopeVersion`, `complexIds` (문자열 배열).
- PATCH 동일 경로: `{"expectedScopeVersion":"0","complexIds":[20]}`. 대표 관리자만, 초대가 유효하거나 수락 대기 중일 때 변경 가능. 버전 불일치 409. 변경 후 버전 증가. 초대 수락 시 현재 범위 재검증. 기존 V29 공동주택 초대는 범위 지정 전 수락 불가.
- 조직 잠금 후 단지 ID 오름차순 잠금, 실제 관리권·검증 상태·대표 관리자 권한 확인. DB trigger는 범위 삽입/수정의 방어선이며 서비스가 최소 개수/최대 개수 및 원자적 변경을 책임진다. 기존 직접 SQL 초대 fixture 허용. 관리권 종료 시 기존 제안은 기록으로 남되 수락·최종 활성화 때 재검증해야 한다. 현재 제안은 어떤 접근 권한도 부여하지 않는다.
- 신규 단지 자동 ADMIN grant는 owner만. 기존 승인 중 최초 ADMIN 생성 흐름은 OrganizationService가 처리. 대표 관리자 단지권 회수 차단. 위임 관리자 실제 권한 회수 및 관리권 종료 이벤트는 6.7.5h/l에서 구현.
- 수락 후 최종 활성화 트랜잭션은 미구현. 전체 권한 체계 적용 전 V28을 해제하지 않는다. UI 6.7.5i. 모든 확장 기능 필수.
