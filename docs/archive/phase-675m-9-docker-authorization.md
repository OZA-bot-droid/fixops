# E-stage 9 — Disposable Docker authorization regression

Baseline: `7987bf391e0d80f22442de0d8de8c46187c44b5e`, FixOps CI run 48218036370, 11/11 jobs successful. E-stage 8 already covers MVC ingress with an actual outbound HTTP client and a Member test server. This opt-in script adds real Member, two WorkOrder containers, PostgreSQL and Redis. It builds the **exact baseline** using `git archive`; changes after the baseline are not tested by this script. The normal `compose.yml`, `.env`, keys and volumes are not used or modified. All database and membership fixture changes happen only in the generated local Compose project; ports are dynamic and loopback-only. No Gateway, AI, MCP or operational activation is involved.

## Run

From the repository root with Python 3.12+, Git, Java 21, Docker Desktop (Linux containers), Compose v2 and sufficient resources to build Java images:

```powershell
python scripts/check_booking_docker_authorization.py --run-isolated --docker-context desktop-linux
```

Use `--docker-context default` when that is the local Docker context. The runner refuses TCP/SSH contexts, exports only the committed baseline sources and generates random temporary credentials and RSA keys. It uses the same service image versions, Dockerfiles, internal ports, and Member authorization URL as the baseline Compose, but a separate minimal topology. For disposable tests only, PostgreSQL uses the isolated `postgres` account rather than production service-specific roles; this does not test least-privilege DB roles. The factory scope has no complex ID, intentionally avoiding unrelated public-data and Asset dependencies.

## Assertions

* Actual signup and login produce a signed JWT and Redis SID; verified personal accounts, owner/technician memberships and a confirmed reservation are seeded in the temporary databases after Flyway migration.
* Both nodes allow authenticated booking reads; actual completion succeeds and same-key replay across nodes persists only one response record.
* Missing bearer, invalid JWT signature, forged WorkOrder Service Key are denied. Redis-only deletion makes the same token fail with 401 on both nodes.
* Isolated membership-row revocation leaves Redis active to prove live authorization denial (403), then restores the grant only inside the disposable DB. The actual self-leave HTTP API subsequently verifies both membership deactivation and DB/Redis session revocation (401).
* Stopping only the test Member container makes both WorkOrder nodes return 503; restarting it restores authorized replay.
* Denied requests check read, same-key mutation, and fresh-key mutation. A repeatable-read snapshot hashes the complete rows of work orders, schedules, proposals, idempotency records, history, assignment history and notification outbox before and after denial. The replay must not mutate those rows.

The test does not exercise Kubernetes networking, Redis replication, distributed transactions, concurrent races or building/household/delegated admin scope. Sequential two-container checks are not a proof of atomic revocation during in-flight requests. No changes to runtime authorization policy, production compose, CI workflow, or feature activation flags. It requires a separate successful Docker run; ordinary CI success alone cannot attest to this opt-in test. Phase 7 remains held; delegated admin and booking tool activation remain restricted.

## Cleanup

The runner attempts project-scoped `down --volumes --remove-orphans --rmi local` in `finally`. It does not prune globally. If Docker stops responding or the process is killed, use the printed project name to identify the orphaned test resources; do not run a global cleanup or target the ordinary `fixops` stack. Test credentials are ephemeral; avoid sharing raw Docker configuration or logs containing secrets.
