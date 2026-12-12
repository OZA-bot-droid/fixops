# Phase 5.7.3–5.7.4: authoritative household scope and JWT preparation
- Current household scope is derived from Member DB: active occupancy, USER membership, verified complex, active management, password set.
- Session scope requires matching member, SID, occupancy, non-revoked DB session and expiration. Resource scope additionally requires exact organization, complex and UNIT location.
- JWT builder prepares account_type and occupancy_version without synthetic email; personal claims preserved.
- Internal authorization prepares a household response for asset/workorder only, with exact unit scope. Public invocation remains disabled.
- Existing Member and Gateway session filters explicitly reject HOUSEHOLD and malformed personal occupancy claims. Existing personal tokens without account_type continue to work.
- No household session is created or issued by public login yet. The internal prepared branches are not active. Before removing gates, implement login/refresh session creation, Redis occupancy binding, asset scope, AI live authorization, notification isolation, frontend guards, actual DB and concurrent reset tests.
- No migration change, no main merge or DB reset.
