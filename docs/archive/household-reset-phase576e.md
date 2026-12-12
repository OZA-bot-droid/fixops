# Phase 5.7.6e — reset race hardening
- Household streaming checks live authorization before queued output and heartbeat; deny emits error and cancels producer. Personal streaming remains unchanged.
- Household create/list/detail/rename responses recheck authorization after DB operations. Message service already rechecks before persistence and return.
- Refresh rejects occupancy-bound sessions before rotating credentials while the release gate is closed.
- Redis helper namespace HOUSEHOLD:memberId:version prevents personal session matching; helpers are not enabled in public login/refresh or gateway.
- Existing reset locks member and sessions, revokes Redis and DB session/token eligibility, closes occupancy. No distributed transaction spans Member/AI/WorkOrder. A check immediately before delivery or write does not eliminate TOCTOU, and old data already delivered cannot be recalled.
- Tests cover queued SSE denial and scope value mismatch, not real concurrent database execution. WorkOrder in-flight mutations, actual login/refresh lock ordering, Redis activation races, booking idempotency, notification isolation and DB integration remain release blockers.
- No migrations or gate changes. No main merge.
