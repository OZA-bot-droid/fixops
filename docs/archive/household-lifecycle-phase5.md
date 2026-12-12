# Phase 5.1–5.4: household activation and reset

- Public POST /api/members/household/activate: origin and CSRF header, Redis rate limit, one-time hashed code, 24h expiry, occupancy-version binding, active organization/management/UNIT verification, BCrypt password length limit.
- Admin POST /api/organizations/{org}/complexes/{complex}/household-accounts/{member}/reset: scope authorization, member lock, session revocation, credential cleanup, occupancy closure, VACANT status. Member ID, login ID and location remain.
- No new migration: V22/V23 already provide required tables.
- Activation does not issue tokens or grant unit access. Household login remains disabled.
- Before enabling login: WorkOrder report/order/schedule/booking owner checks currently use memberId; AI conversation/idempotency/history use member_id; member notifications V20 view requires email verification and legacy resident links. All private read/write and cache/idempotency paths require occupancy isolation and cross-service contract verification. Existing data must not be exposed by merely removing email verification.
- CI and actual empty DB integration, including concurrent activation/reset, remain required.
