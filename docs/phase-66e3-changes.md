# Phase 6.6e-3 — fresh member schema verification

Base: d1ad89b0fbc8312ad4ffbd85ba5c744a07853b50. Actual migration numbering is V1..V26 after renumbering by the user. No migration changes in this phase.

## Checks
- Static: exact migration sequence and absence of five removed legacy table names in migration and Member Java source.
- Disposable PostgreSQL 16: apply all migrations in order, with ON_ERROR_STOP and a transaction per file.
- Required relations, retired relations, retired grant/OTP purpose rejection, common OTP purposes, unique active membership, independent roster move-out, activation/session occupancy foreign keys, unique open occupancy.
- Live notification visibility for staff, factory user and household; building personal USER excluded; household common-area report target distinct from home; reject wrong home and stale occupancy; reject household notification identity changes.

## Limitations
Python syntax verified during package creation; PostgreSQL and Docker were unavailable, so SQL assertions and actual migration execution were not run. Direct SQL execution is not a Flyway or JPA integration test. Existing CI workflow unchanged. Run the checker locally before the eventual full Compose reset. It creates fixture data solely in an isolated disposable database. The fixture deliberately creates a building PERSONAL USER via SQL to test fail-closed notification visibility, not to imply the application permits creating that account.
