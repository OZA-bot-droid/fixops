# Phase 6.7.5e-3 — household account authorization
Base: 70401340623b5508545848df2ac6197cc5815484. Previous CI jobs 10/10 successful. No migration/API shape change. V28/V31 gates remain closed.

| Entry point | Permissions (AND) |
|---|---|
| list/search | HOUSEHOLD_READ |
| generate | HOUSEHOLD_GENERATE |
| issue, all paths | HOUSEHOLD_ISSUE |
| VACANT + MANUAL | additionally HOUSEHOLD_PROFILE_WRITE |
| VACANT + ROSTER | additionally HOUSEHOLD_PROFILE_WRITE and ROSTER_READ |
| PENDING_ACTIVATION reissue | HOUSEHOLD_ISSUE only; no profile change |
| reset | HOUSEHOLD_RESET |

Legacy three-argument scope removed; varargs scope rejects empty permission lists before querying. Organization -> complex locks retained. Additional issuance permissions checked after validating current occupancy and request fields but before any writes, while holding locks. Existing activation code format, validity, response, profile encryption, audit, reset/purge/session revocation, self activation unchanged. Manual profile creation still refuses an eligible roster entry; no roster data is returned. HOUSEHOLD_RESET authorizes lifecycle deletion including profile purge; no extra PROFILE_WRITE required. List returns source metadata only, not plaintext. Existing UI may require multiple permissions for a combined workflow; update in e-j, not grant implicitly. No effective delegated ADMIN activation. Actual delegated integration tests remain for m. No change to residence confirmation/login policy (6.8).

Validation: exact original blobs for five modified Java files; Java syntax only. New JUnit tests cover base and compound permissions and no mutation on denied profile writes. Gradle/JUnit/DB not executed here. Existing CI must pass before subsequent phases.
