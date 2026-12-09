# Phase 6.6e-1 — Remove legacy resident SQL from application code

Baseline: `0279d7380b389a8ae3fb15a14736a5f5b96f8ff3` (`feature/single-org-onboarding`), previous CI success.

## Scope

Fresh-install policy: the user will reset Compose-managed volumes after the cleanup phases. This package does not change existing Flyway files, delete data or deploy services. Apply backend and frontend files together. Phase 6.6e-2 will revise the existing migrations for fresh installations; Phase 6.6e-3 will verify the schema and notification views. Phase 7 remains canceled.

- Roster import: only roster/staging/version/audit changes; preserves HMAC/encryption, preview, FULL acknowledgment, optimistic version checks, transactions and lock ordering. Missing rows never imply move-out. Explicit `MOVED_OUT` changes roster information only.
- Roster management: no old personal enrollment/code/relationship SQL, no automatic session revocation. Keeps organization/complex admin scope, confirmation, row lock, active status, roster version and audit. Move-out and household account reset remain separate until Phase 6.9; do not assume roster registration proves identity or residence.
- Household generation: skips only an already generated household at the same location; preserves cross-scope collision check and activation flow. Removes `legacyBlocked`.
- Membership management: removes retired enrollment/relationship writes; preserves member_complex_access revocation and session revocation on staff role/deactivation changes.
- Notifications: personal USER report recipients must be in FACTORY with null complex; building occupants use version-bound household notification path. Preserves admin and technician fan-out, deduplication, receipt transactions and home-location checks. Database views still require Phase 6.6e-2/3 cleanup.
- Verification: remove resident-specific purpose; generic SMS availability is now `smsEnabled()`. Preserve phone verification, email recovery, email verification, password reset, provider restrictions and demo isolation. Challenge purpose allowlist matches current V15 common purposes (EMAIL, PASSWORD_RESET, MEMBER_PHONE, MEMBER_PHONE_DEMO); email recovery uses its own table and provider purpose.

## API changes

`GET /api/complexes/{complexId}/roster-entries`: each item has `id`, `name`, `building_no`, `unit_no`; no `connection_id`.

`PATCH /api/complexes/{complexId}/roster-entries/{id}/move-out`: request `{ "organizationId": 1, "confirmed": true }`; response data `{ "id": 25, "status": "MOVED_OUT" }`. No `expectedConnectionId` or `linked`. Existing rate limits and no-store remain. The row is locked and must be active; stronger version-based stale-client protection and linked occupancy updates are future lifecycle work.

`POST /api/organizations/{orgId}/complexes/{complexId}/household-accounts/generate`: response data has `totalUnits`, `created`, `skipped`. No `legacyBlocked`.

## Validation

Full modified Java and JSX files have been syntax parsed. This is not full Gradle compilation, JUnit execution, npm build or running database validation. Tests added/updated for roster-only move-out, roster import acknowledgment, SMS helper rename, personal factory notification delivery and removed verification purpose. Repository-wide reference scan is not established by the connector; run the local grep in APPLY.md and review any hits before the migration changes. Historical migrations intentionally still contain old table definitions and notification views at this stage.

No existing tables/migrations removed in this package; do not reset volumes yet just to apply this intermediate step. Do not merge develop until subsequent cleanup and CI verification.
