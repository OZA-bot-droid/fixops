# Phase 6.7.5f-3d — 작업 상태 인가
Base: 37140907afdd8b3c8763c253f722cfae3580ff42

Existing `/internal/authorization/workorder-operation/check` extended:
- WORKORDER_START -> WORKORDER_WRITE (ADMIN), assigned TECHNICIAN.
- WORKORDER_COMPLETE -> WORKORDER_APPROVE (ADMIN), assigned TECHNICIAN.
- WORKORDER_ADMIN_STATUS -> WORKORDER_WRITE (ADMIN only): CANCELLED, REJECTED.
- ASSIGNED requires existing assignment endpoint; REPORTED not a valid next state.
- No legacy fallback. WorkOrderAuthorization checks technician assignment; service retains version, transition, reservation and report synchronization logic unchanged. A manager need not hold READ merely to mutate. Legacy methods retained for booking migration. Completion is not a separate approval workflow; technician completion remains possible.
- Automatic booking cancellation and report status sync are consequences of authorized status change, not independent booking/report requests.
- No migration or activation change; deferred activation gate remains. Cross-service revocation race and existing assetId scope validation remain open before activation.
