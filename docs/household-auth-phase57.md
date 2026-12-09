# Phase 5.7.1–5.7.2: login namespace and session binding
- PR #2 CI at 1131c15 passed contract, frontend build, Java test/build and Python import checks. Python CI did not execute pytest; add targeted occupancy authentication tests.
- POST /api/members/login accepts exactly one of email or loginId, plus password. Existing email requests remain valid. Rate-limit namespaces are separate.
- Household login remains deliberately denied, without querying or disclosing household status or issuing tokens. The new request contract is not a usable household login.
- V24 binds future auth_sessions to (member_id, occupancy_version) with FK; personal sessions remain NULL. Current personal issue path rejects a non-null version.
- Next: implement trusted live occupancy scope and session/refresh binding, scope validation at gateway/member and downstream boundaries, notification isolation, frontend guards, end-to-end reset race tests. Do not enable household JWT or AI public access before these are verified.
- No prior migrations edited; no DB reset or main merge.
