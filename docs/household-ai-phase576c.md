# Phase 5.7.6c — live household AI authorization foundation
- Member prepares a chat-only AI decision for the exact complex and active household occupancy, including an Asset UNIT check and session recheck. No location parameter or RAG permission.
- AI validates response identity, role, complex and occupancy against trusted context. HTTP failures deny access. Conversation service rechecks before execution/persistence, cached return and final response.
- Household live model token callbacks are disabled; SSE emits final buffered text only after service returns. This reduces leakage during reset but does not provide atomic cross-service cancellation or eliminate the final delivery race.
- Public household JWT remains blocked in AI, Member and Gateway; Member householdDecision remains unreachable. RAG and inventory tools remain staff-only.
- Remaining: end-to-end session issuance/refresh, all route response rechecks, SSE delivery-time checks, MCP, notification isolation, SQL integration and reset concurrency tests.
- No migration changes or main merge.
