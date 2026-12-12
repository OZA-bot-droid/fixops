# Phase 5.6b — AI request context propagation
- Internal VerifiedUserContext includes account_type and occupancy_version, excluded from legacy serialized user shape.
- API ownership calls and service persistence, idempotency, streaming shared service and summary history receive the occupancy scope. Personal calls retain default zero.
- Household public JWT authentication and chat scope remain denied until Member live authorization, session/reset race tests and cross-service isolation are complete. No household access is enabled in this phase.
- No new migration; uses AI revision 20261208_001.
