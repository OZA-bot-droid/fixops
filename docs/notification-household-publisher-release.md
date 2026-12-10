# Household notification publisher admission

The publisher admits complete V3 household events and personal V1/V2 events. Both selection and claim require the same home/occupancy predicate. Historical incomplete rows remain parked; no inference or backfill. Existing unpublished eligible rows are replayed by the normal scheduler. Member validates original occupancy and home for resident recipients and live scope for staff. Broker confirms and receipt deduplication remain unchanged.

Local/demo activation requires FIXOPS_MESSAGING_ENABLED=true and FIXOPS_NOTIFICATION_CONSUMER_ENABLED=true, a dedicated broker user and random password of at least 32 characters. Start the messaging profile and recreate member and workorder containers. Production flags remain opt-in. Verify actual broker delivery, recipient visibility and stale occupancy rejection before production activation. No DB reset or receipt deletion.
