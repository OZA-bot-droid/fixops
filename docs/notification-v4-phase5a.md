# Phase 5-A/B — notification V4 candidate contract

Design and schema only. No producer, consumer binding, database migration or feature activation.
Existing V1 personal report, V2 technician assignment, V3 household occupancy/home contracts remain unchanged. V1/V2 decoder rejects non-null occupancy even where older schemas permit it. Existing exchange fixops.events, exact workorder routes, member.notification.queue, retry (10/30/60 seconds), DLQ, 16 KiB envelope, UUID/message ID validation, transactional receipts and after-commit signals remain unchanged.

V4 uses a closed envelope, canonical UUID eventId (same across retry, equals AMQP messageId), nullable operationId (correlation only, not receipt identity or authorization), UTC time, decimal-string positive signed BIGINT IDs and typed event-specific subject. RAG document IDs are BIGINT in the current RagDocument model. Candidate route registry is separate from active topology. No arbitrary text, recipient list, role, permission code or credentials. Location and complex are nullable in the envelope; event-specific scope and authoritative source facts must be verified before activation. Booking household subject requires original home and occupancy together; never infer current occupancy.

Candidate event subjects are provisional. Member join decision for pending/rejected applicants cannot use existing active-membership inbox without a separate authorized design. Inventory requester and decision fields reflect PartRequestResult; decision semantics including approval cancellation need source verification. AI requester and booking participant facts require source verification. Asset registration uses resource and scope only. No publisher-selected recipients. OperationId must identify a committed operation, not delivery attempt; correlate only same operation, event and requester.

V18 event_type CHECK and V32 live delegated ADMIN visibility are WorkOrder-specific. Both writes and read/count/mark authorization must change before admitting a new event. Preserve legacy migration files. Transactional outbox per producer, no cross-service DB access, publisher confirms and mandatory returns; consumer validates schema, exact route, message identity, authenticated source and authoritative recipient eligibility. Remote authorization failure retries, never grants access. Receipt and recipient inserts atomic; conflicting reuse of eventId must be rejected in V4. No wildcard bindings. Retain household reset isolation and all existing retry/DLQ behavior.

5-B: draft schema and route registry plus contract tests in CI; no runtime acceptance.
5-C: exact topology and compatibility tests, keep publishing disabled.
5-D/E: decoder/dispatch, additive migrations and event-specific recipient/live read policies; unsupported events fail closed.
5-F: real broker/PostgreSQL tests including mixed versions, revocation, duplicates, rollback and DLQ.
6: enable each publisher after its own admission gate. Deploy compatible consumers first; disable V4 producers and drain/quarantine V4 messages before rollback to legacy consumers. Never delete receipts or reset DB.

Schema validation is structural only; not proof of authorization or delivery. V1–V3 remain unchanged.
