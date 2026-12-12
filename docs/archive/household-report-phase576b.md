# Phase 5.7.6b — Household report targets
- Member-to-Asset GET /internal/member/units/report-target reuses MEMBER_UNIT_INTERNAL_KEY, checks exact organization/complex/location, active ancestry, legal hierarchy, UNIT or COMMON_AREA only.
- Member verifies the household's own active UNIT and allows the same UNIT or an active common area in the same complex. Other units and complexes are denied. A live session recheck follows the Asset lookup.
- WorkOrder authorization response echoes the validated target location; Asset household-unit reads retain exact home UNIT restriction. This is prepared behind the existing disabled household branch in InternalAuthorizationController.
- Common areas at building or complex root follow the same rule.
- Report DTO currently has locationId but no assetId; individual equipment validation is not implemented here. Existing personal ReportService location TODO remains. Household common-area selection UI, cross-location own-report listing, booking policy and direct API tests remain required. No migration or login activation.
