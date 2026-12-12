# Phase 5.6a — AI occupancy persistence foundation

- Zero denotes existing personal-account data; positive occupancy versions denote a household occupancy period.
- Alembic revision 20261208_001 follows 20261203_001. Existing revisions are unchanged.
- Conversations, idempotency keys, summary owner checks, older history queries and write transactions have explicit occupancy scope parameters. Existing personal callers use zero.
- Household access remains fail-closed at the AI JWT dependency. This is intentional: API/service/streaming context propagation and live Member authorization are still required. Do not activate household AI or remove the guard until those paths and race conditions are tested.
- AI USER chat currently bypasses live document authorization; household flow must use current organization, complex and occupancy from trusted Member data, not frontend headers.
- Regression tests must cover previous-occupant conversation UUID, idempotency replay, summaries, cached responses, request leases, and concurrent reset/streaming. No previous conversation is deleted by this migration.
- This change is a persistence foundation, not completion of Phase 5.6 or a production release.
