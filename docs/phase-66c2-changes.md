# Phase 6.6c-2 — Legacy resident API removal

Base: `6c603896c4ae152e2287b8ee3982b2ed798eb33a` (`feature/single-org-onboarding`).

Remove the personal resident enrollment, registration code, direct application, review and old management controllers/services. Retain ManualRosterService, roster import, email verification and household lifecycle. ManualRosterController now uses RosterEntryManagementService for listing and confirmed move-out. Existing endpoint and JSON contracts, scope locks, rate limits, roster version and audit semantics are preserved. No DISCONNECT route is exposed. No schema or data reset is included. Existing legacy grant and credential cleanup SQL is temporarily retained to prevent orphaned access until Phase 6.6d/e; it does not create or migrate accounts. The separate household reset workflow remains unchanged.

Delete obsolete legacy-only unit tests and opt-in resident lifecycle integration runner; retain current CI workflow and all shared/household tests. Replacement roster tests cover confirmation, invalid IDs, non-admin, stale and cross-organization links, and successful move-out. The old integration runner is removed because its services no longer exist; a replacement household/roster integration test is needed in Phase 8. Do not consider the replacement unit tests equivalent to integration coverage.

Phase 6.6d removes residual Gateway route and public policy allowlist, and audits shared authorization paths. Until then the old URI may be routed but has no corresponding controller. Phase 6.6e removes shared SQL references and only then adds a forward migration. Existing Flyway history stays unchanged. No production deployment before the complete cleanup and integration verification.
