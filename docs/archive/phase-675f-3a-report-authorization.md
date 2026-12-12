# Phase 6.7.5f-3a — 신고 인가
기준: 48ba7ed93ce93c17aa75690bd1f43339de6b8bea.
POST /internal/authorization/report-operation/check: workorder 키 + JWT, organizationId, complexId, operation (REPORT_READ/REPORT_MANAGE). Member DB의 유효한 ADMIN 권한 또는 TECHNICIAN의 기존 정확한 조직/단지 범위(READ만)를 검증한다. 응답의 operation, scope, role, accountType, adminKind를 WorkOrder에서 검증하며 403 이후 fallback 금지. 기존 신고 소유자 및 세대 occupancy 검증, 기술자 미접수 신고 제한 유지. 기존 OWNER-only API, 작업지시·예약 인가 및 위임 관리자 활성화 gate 유지. 신규 DB migration 없음. ADMIN 본인 신고 경로는 아직 기존 정책이며 후속 단계에서 별도 검토.
