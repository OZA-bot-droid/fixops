# Phase 5.7.6d — MCP authorization hardening
- AI Inventory tools are PERSONAL ADMIN/TECHNICIAN only. Allowlist check precedes the single MCP call.
- MCP forwards original Bearer and scoped organization/complex from authenticated service headers; Inventory/Member retain final authorization. Inventory explicitly rejects household and occupancy-bearing decisions.
- Targeted CI tests cover single invocation, household tool exclusion and downstream 403 propagation.
- Only ping and Inventory tools are registered. Booking, Asset and WorkOrder adapters are not registered. The dormant schedule gRPC Python client still uses reserved asset_id/duration_minutes fields and lacks delegated metadata. Do not register it until the current work_order_id contract and credentials are implemented and tested.
- Household public login and AI JWT gates remain closed. No migration changes. End-to-end reset/concurrency tests remain.
