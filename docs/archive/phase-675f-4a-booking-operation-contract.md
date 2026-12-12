# Phase 6.7.5f-4a — Booking operation authorization contract

Base: cca0965655d44b49ba1e528916bd21630b36dde3. No migration, no env change. Existing callers remain unchanged until 4b–4d.

POST /internal/authorization/booking-operation/check; JWT + workorder service key only. Request: organizationId, complexId (nullable for factory), locationId (nullable for lists), operation. Response echoes scope and operation, memberId, membershipId, role, organizationKind, accountType, allowed, adminKind for ADMIN, and occupancyVersion/homeLocationId for HOUSEHOLD. No fallback after denial. ADMIN permissions use the live batch policy. Non-admin decisions derive from live membership or existing household report target policy. Caller MUST enforce resource ownership, assigned technician, negotiation turn, booking state and role restrictions. No household scope widening: household requires exact complex and explicit location as before.

| Operation | ADMIN grant | Non-admin roles |
|---|---|---|
| BOOKING_ADMIN_READ | BOOKING_READ | none |
| BOOKING_STAFF_READ | BOOKING_READ | TECHNICIAN |
| BOOKING_REQUESTED_READ | BOOKING_READ | USER |
| BOOKING_READ | BOOKING_READ | TECHNICIAN, USER |
| BOOKING_WRITE | BOOKING_WRITE | TECHNICIAN, USER |
| BOOKING_APPROVE | BOOKING_APPROVE | TECHNICIAN, USER |

Member direct household filter adds exact POST path only; gateway external policy unchanged. Household login/activation gates remain unchanged. New endpoint proves scope, not booking participation. The existing booking owner check must additionally compare reporterHomeLocationId to decision.homeLocationId in 4b before switching callers. Requested-list household behavior is not broadened. No delegated ADMIN activation.

Validation: original blob hashes checked, syntax parser and ZIP integrity only; Gradle/JUnit/HTTP not run locally. CI required.
