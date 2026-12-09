# Phase 6.7.5f-1 — 내부 ADMIN 업무별 인가

Baseline: `0fead3f473dc278bf0509490268e1ceebd9c0b33` (hotfix CI 10/10 success).

## Contract

`POST /internal/authorization/permissions/check` — existing Bearer access token and `X-FixOps-Service`, `X-FixOps-Service-Key` headers. Service credentials are unchanged. The authenticated Member JWT/session filter still applies. This endpoint is ADMIN-only. Request example:

```json
{"organizationId":10,"complexId":20,"permissionCodes":["WORKORDER_READ","WORKORDER_ASSIGN"]}
```

1–16 unique exact codes, all required. Each service may only submit its own explicit allowlist in `ServicePermissionPolicy`. No wildcard, bundle code or owner-management permission. `complexId:null` is organization scope, never every complex. BUILDING complex and organization permissions must be checked separately; FACTORY permits only factory-compatible codes at organization scope. Inventory permissions are organization-wide; the caller must not present a complex ID as the permission scope. If the resource itself requires additional complex restrictions, verify those separately. Invalid scope, unknown/missing permission, non-ADMIN, wrong credential: fail closed; malformed bean-validation input follows existing 400 contract.

Response: `Api.ok` envelope with `allowed`, `memberId`, `membershipId`, `organizationId`, `complexId`, `organizationKind`, `role=ADMIN`, `adminKind=OWNER|DELEGATED`, `accountType=PERSONAL`, `permissionCodes`. `Cache-Control: no-store`. Null complex is represented explicitly in the map (serialization settings may omit null fields). Membership and permission decision use one SQL statement/snapshot, no permission cache. Existing Member `require` unchanged.

## Migration rules

- Existing `/check` and `/assignment-target` unchanged, including OWNER-only legacy ADMIN gate. TECHNICIAN/USER/HOUSEHOLD existing checks unchanged. New endpoint not yet called by other services. Do not fall back to `/check` on permission denial, timeout, invalid response, or missing fields; callers must derive their required permissions from the server-side operation and choose the correct existing non-admin path without trusting arbitrary client role input. Service-specific unified role/operation handling is a subsequent implementation task.
- ADMIN authorization success is not resource authorization: verify resource organization, complex, location, state and assignment in the owning service; a null organization scope does not authorize arbitrary complex resources. Check response member/org/scope/role/permission set matches request. Map dependency failures to existing service error contract, not success.
- A cross-service DB snapshot cannot make the downstream mutation atomic with Member revocation. Revalidate sensitive transitions as necessary; session revocation/version and consistency strategy remain phase l/m. No claim of measured latency improvements.
- V28/V31 activation and effective grant gates remain intact. No schema/env/Gateway changes. Existing AI household admission issue is not modified here; phase g handles AI/MCP/gRPC policy.
- Follow-up f-2: Asset; f-3: WorkOrder and assignment-target; f-4: booking; f-5/6: inventory; f-7: integration. AI caller migration phase g. No delegated activation until all are complete.

## Validation

Java syntax parse, exact original Git blob comparison, ZIP integrity. Added 11 mock tests and PostgreSQL SQL mirror fixtures. Gradle, JUnit and PostgreSQL execution not available locally; run existing CI. SQL mirrors need maintenance when the production predicate changes. Positive delegated DB integration remains blocked until the activation gate is deliberately removed in the later authorized phase.
