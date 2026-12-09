# Phase 6.7.5f-5e-5e-1: Inventory receipt integrity and deployment contract

## Authorization contract
All Inventory endpoints require live Member authorization. PART_READ: list/detail/image; PART_WRITE: create/update/image/activate and admin deactivate; STOCK_READ: usages/movements; STOCK_WRITE: receipt/adjust and admin usage/return; PART_REQUEST_READ: list/image; PART_REQUEST_WRITE: create/reactivation request; PART_REQUEST_APPROVE: approve/reject; approval changing a part requires both PART_REQUEST_APPROVE and PART_WRITE. Technician rules remain separately enforced by Member. BUILDING inventory permissions are organization-level, with validated complex scope for technician and work-order usage. FACTORY uses null complex.

## Linked receipt
A linked request must be APPROVED, STOCK, quantity > 0 and not yet received. Existing requests bind to exact part ID; previously unregistered requests bind to a part in the same organization with case-insensitive matching SKU. Actual delivered quantity may differ from requested quantity (existing operational policy). Invalid linkage rolls back balance and movement. Replay validates original actor and payload. UI locks the requested SKU before registration. No historical data rewrite.

## Secret injection matrix
| Secret | Recipients |
|---|---|
| INVENTORY_AUTHZ_KEY | member, inventory |
| WORKORDER_AUTHZ_KEY | member, workorder |
| INVENTORY_WORKORDER_SERVICE_KEY | inventory, workorder |

Generate independently using a cryptographic random generator, at least 32 random bytes encoded base64url (43 characters minimum), do not reuse values. Example local command: python -c "import secrets; print(secrets.token_urlsafe(32))". Never commit or log values. Compose and scripts/dev.py currently map these keys to intended services; check effective runtime environment, not only .env. Do not paste docker compose config output containing secrets into tickets. Local dev inherits process environment; use a clean shell. Missing/invalid credentials must fail closed; no fallback to public work-order API. Rotate matching values on both peers together. No Kubernetes manifests are supplied in this step; future EKS must use separate Secret references per workload, private ClusterIP services and NetworkPolicy allowing only intended peers. Do not publish internal service ports.

## Deployment gate
V28 requires fresh organization data, and V28/V31 deliberately block delegated activation/effective grant inserts. Do not disable those gates or reset existing databases as a deployment workaround. AI and remaining service authorization/activation must be reviewed before multi-admin activation.

## Remaining required checks (not claimed executed)
- Member PostgreSQL migration-backed effective permission query tests (owner and denied actor; delegated fixtures without weakening production gate).
- Gateway HTTP filter chain test with authenticated and anonymous requests; direct service ingress isolation.
- Verify runtime secret validation and deployment smoke tests; real browser role and full service E2E.
- Review all service authorization and finalize deployment documentation before activation.
