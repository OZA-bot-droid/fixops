# Phase 6.7.5e-2 — roster and household profile authorization
Base: 650c2c5ae711ac5c02d0655d716f87dbab2f44ed. No schema or API shape changes. V28/V31 activation gates remain closed.

| Entry point | Required permissions (AND) |
|---|---|
| RosterService.upload | ROSTER_WRITE + ROSTER_READ (returns existing-roster comparison) |
| RosterService.preview/errors | ROSTER_READ |
| RosterService.commit | ROSTER_WRITE |
| ManualRosterService.registerManual | ROSTER_WRITE |
| RosterEntryManagementService.list | ROSTER_READ |
| RosterEntryManagementService.moveOut | ROSTER_WRITE |
| HouseholdRosterCandidateService.find | ROSTER_READ |
| HouseholdProfileReadService.read | HOUSEHOLD_PROFILE_READ |
| HouseholdProfileLinkService.link | ROSTER_READ + HOUSEHOLD_PROFILE_WRITE |

All checks use live AdminPermissionPolicy with exact organization/complex scope. Existing organization -> complex transaction locks are retained. No invitation proposals count as grants. Existing profile cryptography, audit, current occupancy constraints, rate limits and API responses are unchanged. Roster upload needs both permissions because it returns preview metadata including existing roster comparison. Commit, manual entry and move-out do not expose full roster data. No implicit read/write implication. Existing owner-only operational behavior is preserved for eligible personal verified owners with active scope.

HouseholdAccountService retains the legacy 3-argument scope for unmigrated issuance/reset and account-list callers. New varargs scope is used by migrated profile/candidate services. e-3 must migrate all remaining callers and remove the old scope after updating tests. In particular, issuing with MANUAL must require profile write, and ROSTER must require profile write plus roster read. Do not activate delegates before all service authorization is completed. No changes to frontend or active permissions. Existing UI may expose buttons that return 403 until e-j.

Validation: exact remote blob comparison of all 13 modified Java files; syntax parsing only, no Gradle/DB run here. New and modified Mockito tests run in CI after push. Full cross-service authorization and concurrency testing remain required.
