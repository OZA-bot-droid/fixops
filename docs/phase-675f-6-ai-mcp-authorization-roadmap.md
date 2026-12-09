# Phase 6.7.5f-6 AI/MCP authorization roadmap

Baseline cea172c, CI 48163667579 success. V31 catalog: AI_CHAT is COMPLEX for BUILDING, AI_DOCUMENT_READ/WRITE are ORG; FACTORY uses null complex. STATISTICS_READ exists but is not allowed by the AI ServicePermissionPolicy; do not grant or implement it implicitly. Existing Member /internal/authorization/permissions/check already supports the three AI permissions. Non-admin and household policies remain separate.

Audit: conversations.py currently uses membership-based authorize_document_access for staff chat, while several history/CRUD routes only recheck household scope. documents.py has six ADMIN-only handlers using membership checks. document_tools.py rechecks membership at tool execution but not administrator document-read grants. Existing MCP forwarding must be audited per tool and target endpoint before claiming complete protection.

Mandatory sequence:
1. Implement exact ADMIN permission client and tests (this commit; not yet wired into routes). Strict identity, scope, operation and error checks; no legacy fallback. Existing non-admin paths unchanged.
2. Wire AI_CHAT to every administrator conversation entry, CRUD/history/replay, stream execution and delivery; verify revocation and stored scope. Preserve household/technician behavior; audit personal USER admission.
3. Document APIs: enforce organization-level AI_DOCUMENT_READ for list, AI_DOCUMENT_WRITE for mutation; separately validate requested complex access using existing live scope checks. Preserve document grants and visibility; never confuse permission scope with data scope.
4. RAG tools and history/source revalidation: require document read at execution and delivery; prevent stale conversation evidence after permission revocation; keep technician grant rules.
5. MCP audit: per-tool allowlist, user JWT and exact scope propagation, target service operation enforcement, gRPC booking authorization, no service-key-only privilege escalation. Confirm statistics design separately before adding permission.
6. Frontend shared context: chat and document menus/routes/actions; preserve technical and household flows.
7. Contract and regression tests, documentation, deployment smoke/E2E gates. Actual browser/full stack and Kubernetes remain unverified. Do not activate delegated administrators until all services and activation transaction pass final review; Phase 7 held.

Each stage requires previous CI success. No production migration or permission activation in stage 1.
