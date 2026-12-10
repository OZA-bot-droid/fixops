# Phase 5-C — staged V4 topology

The existing fixops.events exchange, member.notification.queue, three exact legacy bindings, retry delays, return exchange and DLQ are unchanged. Six V4 candidate bindings are defined by a pure Java builder and checked against the JSON route registry in CI. The builder is not a Spring bean and is not called from the active topology. No activation environment flag is exposed in this phase: the current decoder rejects V4, and premature live bindings would send valid V4 messages to the legacy consumer's DLQ.

Admission requires the Phase 5-D/E decoder, dispatch, event-specific authorization and live visibility policy. Only admitted routes may later be declared; do not use a wildcard. Deploy compatible consumers before any route admission or publishing. RabbitMQ durable bindings persist independently of application configuration: on rollback, stop V4 publishers, drain or quarantine V4 deliveries (including retry queues), explicitly remove V4 bindings, then deploy legacy consumers. Merely changing an environment flag does not remove existing bindings.

No actual broker declarations, migration, credentials, or publisher changes in this phase. Tests cover declaration shape, candidate registry parity, and default exclusion, not live broker delivery.
