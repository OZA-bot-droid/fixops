import { householdId, selectedRosterCandidate } from "./householdRosterSelection.mjs";
export function canLinkProfile(row) {
  return ["PENDING_ACTIVATION", "ACTIVE"].includes(row?.occupancy_status) && ["NONE", "MANUAL"].includes(row?.profile_source);
}
export function profileLinkRequest(row, result, selected, confirmed) {
  if (!canLinkProfile(row) || !result || result.memberId !== householdId(row.member_id) ||
      result.occupancyStatus !== row.occupancy_status || result.occupancyVersion !== String(row.occupancy_version) ||
      (typeof row.occupancy_version === "number" && !Number.isSafeInteger(row.occupancy_version)) ||
      result.rosterVersion === null || !selectedRosterCandidate(result, selected) ||
      (row.profile_source === "MANUAL" && confirmed !== true)) throw new Error("INVALID_RESPONSE");
  return { expectedOccupancyVersion: result.occupancyVersion, expectedOccupancyStatus: result.occupancyStatus,
    expectedProfileSource: row.profile_source, rosterVersion: result.rosterVersion, rosterEntryId: selected,
    confirmReplaceManual: row.profile_source === "MANUAL" };
}
