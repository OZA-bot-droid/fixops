# Phase 6.7.5e-4 — 구성원/기술자 관리 인가
Base: 2743b9ae831c9c4915c029c91d020bb99400a27e.

- MEMBER_READ: organization-wide personal membership directory; household rows additionally require current verified complex scope and HOUSEHOLD_READ (owner implicit). No profile plaintext is added.
- TECHNICIAN_INVITE: technician issuance and issuer revalidation at acceptance. Factory USER invitations and ADMIN invitations remain owner-only. Existing invitee verification is rechecked under member lock before staff membership creation.
- TECHNICIAN_MANAGE: organization-wide technician deactivation; complex access mutation additionally requires current actor complex scope and verified management. Factory USER deactivation and all generic role changes remain owner-only. ADMIN removal/self-leave is blocked until dedicated lifecycle in h. Personal non-admin self-leave remains available. Household lifecycle is unchanged.
- Complex access directory requires MEMBER_READ and exact verified active complex scope. Organization/complex locks cover checks and operations.
- Legacy join decisions/list remain owner-only. MemberAdminQueryService detail/audit and complex registration/management listing are e-5, not yet migrated. V28/V31 gates remain intact. No schema, token, UI or environment changes.
- TECHNICIAN_MANAGE is organization-wide by design (deactivation affects all grants). Complex grants are limited to actor's assigned complexes. Existing role change UI may offer unavailable actions until j. No delegated ADMIN account can yet activate.
- Tests are mocked unit tests; Java syntax check does not prove compilation or runtime behavior. CI must validate full member build. Real delegated E2E remains m.
