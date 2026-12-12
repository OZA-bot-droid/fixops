# 프론트 화면 및 WBS

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

App.jsx에서 확인된 라우트:

| 영역 | 경로 |
|---|---|
| 공개 | /login, /signup, /household/activate, /forgot-password, /forgot-email |
| 공통 | /member, /profile, /email-verification, /member/applications |
| 세대 | /household/profile, /workorder, /booking, /member |
| 조직 | /organizations/apply, /organizations/join, /complexes/register, /complexes/manage |
| 관리자 | /households/manage, /roster, /members/permissions, /members/manage, /audit |
| 업무 | /asset, /inventory, /workorder, /booking, /ai |
| 플랫폼 | /platform/organizations, /platform/complex-managements |

/complexes/access는 /members/permissions?tab=complex로 redirect. 세대 계정의 Protected allowlist는 member, workorder, booking, household/profile. AI는 ADMIN/TECHNICIAN 및 권한 가드. UI guard는 API 권한 검증을 대체하지 않는다.

공통 UX: 인증 복구/로그아웃 실패 안내, 공통 Input/Modal/Toast, 권한별 Sidebar. 대량 계정 UI는 진행·결과·오류별 조회 및 재시도를 검증한다. 실제 화면 스크린샷 및 반응형 상태는 브라우저 E2E 후 추가한다.

| 담당 영역 | 시연 전 산출물 |
|---|---|
| Member/Gateway | 조직·세대·권한·세션 검증 |
| Asset | 단지·동호·설비·카테고리 검증 |
| WorkOrder | 신고·배정·예약 검증 |
| Inventory | 요청·재고·원장 검증 |
| AI/MCP | RAG·Tool·이력 보안 검증 |
| 전원 | 통합 회귀·시연 리허설·문서 동결 |

기존 20일 WBS는 계획 이력으로 유지하고 실제 수행 일자와 완료 상태는 16/20 문서에 근거와 함께 기록한다.
