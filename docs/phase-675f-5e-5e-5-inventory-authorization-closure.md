# Phase 6.7.5f-5e-5e-5 — Inventory authorization closure and release gates

Baseline: 569f692; FixOps CI 48162992636 successful. Scope: feature/single-org-onboarding. This closes the planned code-level Inventory authorization work subject to new CI success, not production deployment approval.

## Controller audit (23 handlers, 24 authorization calls)
All paths below are service-relative; Gateway public prefix /api.
| Controller | Handler | Operation |
|---|---|---|
| Part | GET list/detail/image (3) | PART_READ |
| Part | POST JSON/multipart, activate, PUT image, PATCH detail (5) | PART_WRITE |
| Part | POST deactivate (1) | PART_DEACTIVATE |
| Request | POST JSON/multipart/reactivations (3) | PART_REQUEST_WRITE |
| Request | GET list/image (2) | PART_REQUEST_READ |
| Request | POST approve/reject (2) | PART_REQUEST_APPROVE |
| Request | conditional approval mutation | PART_REQUEST_APPROVE_CHANGE |
| Stock | POST receipts/adjustments (2) | STOCK_WRITE |
| Stock | POST usages/usages/batch/returns (3) | STOCK_USAGE |
| StockQuery | GET movements/usages (2) | STOCK_READ |

Admin PART_DEACTIVATE maps to PART_WRITE; STOCK_USAGE maps to STOCK_WRITE; composite approval requires PART_REQUEST_APPROVE and PART_WRITE. Technician admission is separately evaluated by live Member policy, not an administrator grant. Inventory scope is organization-level, with exact complex context for building technician and work-order usage. Factory complex is null. Frontend permissions are advisory; backend is authoritative.

## Component verification
Previous CI includes PostgreSQL receipt/rollback/replay tests, Member effective grant tests using migrated PostgreSQL, Gateway filter-chain tests, WorkOrder internal check tests and frontend permission matrices. New loopback tests cover every Inventory operation, exact headers/scope, mismatched response, missing credentials, HTTP errors and redirects; WorkOrder→Member redirect regression added. Loopback servers are fixtures, not live Member/WorkOrder servers. New CI pending until workflow finishes.

## Deployment acceptance checklist (not executed here)
- Run python scripts/dev.py credentials-check; use distinct secrets and verify actual workload injection without logging values. Direct Compose startup bypasses script preflight.
- Start full stack with disposable database; verify Flyway, health, Redis session and authenticated Gateway requests.
- Confirm direct internal ports are not publicly reachable; test internal path denial at external ingress.
- Exercise owner and technician part/request/receipt/usage/return flows, cross-org and cross-complex denials, unavailable Member/WorkOrder and no unintended ledger changes.
- Browser verification: menu/route/tab and button grants, refresh/revocation, no unauthorized auxiliary calls; delegated UI scenarios require isolated fixtures until activation gate is implemented.
- Kubernetes manifests, Secret injection and NetworkPolicy are future deployment work, not implemented or validated here.
- Review remaining AI/MCP authorization and administrator activation transaction. V28/V31 guards remain in force; no production trigger bypass. Phase 7 remains held.

Known residuals: actual browser and multi-service E2E not run; direct compose can override env from shell; new part creation and initial receipt are separate requests (not atomic); requested versus delivered quantity may differ by existing policy. No production approval implied by component CI. See previous deployment-contract and credential-preflight documents.
