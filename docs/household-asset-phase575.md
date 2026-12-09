# Phase 5.7.5 — Asset household UNIT read
- GET /api/locations/household-unit and /api/assets/household-unit require organizationId, complexId, locationId.
- Member receives exact location scope and must return HOUSEHOLD, BUILDING, USER, positive occupancyVersion. Legacy broad read and write paths reject household decisions.
- Asset queries exact organization/complex/location and requires an active UNIT with active ancestors. Equipment results use limited report-option DTO, not full management DTO.
- Existing ADMIN/TECHNICIAN read/write behavior and personal report paths unchanged. No common-area expansion in this phase. Existing personal USER report option calls omit location; their existing Member authorization mismatch is a separate issue to resolve.
- Member and Gateway release gates remain closed; these endpoints cannot yet be used by household accounts. No migration changes.
- Required tests before release: real DB, cross-unit, inactive ancestor, revoked occupancy/session, management handover, common-area policy and WorkOrder validation. No main merge.
