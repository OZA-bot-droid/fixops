# F-stage local delegated administrator candidate

Base remote: e36d56c3a80897b6ae47e9e3090462fbe5dbf492 (previous CI 11/11, not this patch).

- v2 preserves the existing local onboarding policy, tests and Guard (manage/register split). The local contract regression must pass before applying. No overwrite of those three files.
- Preserve existing invitations, token validation, 24h acceptance, scopeVersion, catalog and permission proposal flow.
- V33 conditionally admits only accepted and explicitly activated invitations. Existing V28/V31 files are unchanged; unadmitted delegates and direct OWNER grants remain denied. Deferred commit constraint requires exact prepared scopes and grants at activation.
- Owner-only activation, live state read, replacement, revoke. Recheck eligibility and single affiliation under locks. Existing sessions revoked through AuthService. Transfer remains prohibited. Generic role and complex grant paths cannot manage active delegates.
- Frontend panel adds activation, active state edit and revoke. Explicit local switch FIXOPS_DELEGATED_ADMIN_ENABLED defaults false. Disabling switch does not revoke existing active grants: revoke them before switching off. Do not deploy to production before E-stage and full cross-service review.
- New PostgreSQL regression source is included; run member Gradle tests with Docker and full CI. Node policy tests run offline. No Docker/Gradle runtime verification performed in packaging environment. Frontend build and actual account/SMTP/session workflow must be validated locally.

Local workflow: OWNER opens member management -> invite personal email and verified complex scope -> recipient accepts using existing organization code form -> OWNER configures and saves permissions -> activate -> recipient signs in again -> verify allowed and denied operations -> replace or revoke. Confirm cross-organization denial, session invalidation, rejected direct ADMIN role edits, owner protection and stale-state rejection. Phase 7 held. Existing ordinary DB volumes must be backed up before migration; use disposable DB for initial validation. Do not edit old migrations or disable triggers.
