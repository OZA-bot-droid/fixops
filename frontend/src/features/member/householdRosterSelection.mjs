// IDs and versions are exact decimal strings; never coerce API IDs to Number.
const idPattern = /^[1-9][0-9]{0,18}$/;
const versionPattern = /^(0|[1-9][0-9]{0,18})$/;
const maxLong = 9223372036854775807n;
function decimal(value, pattern) {
  return typeof value === 'string' && pattern.test(value) && BigInt(value) <= maxLong;
}
export function householdId(value) {
  const id = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value;
  if (!decimal(id, idPattern)) throw new Error('INVALID_RESPONSE');
  return id;
}
export function parseRosterCandidates(data, expectedMemberId) {
  const fail = () => { throw new Error('INVALID_RESPONSE'); };
  if (!data || data.memberId !== householdId(expectedMemberId) ||
      !['VACANT', 'PENDING_ACTIVATION', 'ACTIVE'].includes(data.occupancyStatus) ||
      !decimal(data.occupancyVersion, versionPattern) ||
      (data.rosterVersion !== null && !decimal(data.rosterVersion, versionPattern)) ||
      !Array.isArray(data.candidates) || data.candidates.length > 100 ||
      data.candidateCount !== data.candidates.length) fail();
  const count = data.candidates.length;
  if (data.matchType !== (count === 0 ? 'NONE' : count === 1 ? 'SINGLE' : 'MULTIPLE') ||
      (count > 0 && data.rosterVersion === null)) fail();
  const seen = new Set();
  const candidates = data.candidates.map(c => {
    if (!c || !decimal(c.rosterEntryId, idPattern) || seen.has(c.rosterEntryId) ||
        typeof c.name !== 'string' || !c.name.trim() || c.name.length > 100 ||
        typeof c.maskedContact !== 'string' || !/^\*\*\*-\*\*\*\*-\d{4}$/.test(c.maskedContact)) fail();
    seen.add(c.rosterEntryId);
    return { rosterEntryId: c.rosterEntryId, name: c.name, maskedContact: c.maskedContact };
  });
  return { memberId: data.memberId, occupancyStatus: data.occupancyStatus,
    occupancyVersion: data.occupancyVersion, rosterVersion: data.rosterVersion,
    matchType: data.matchType, candidateCount: count, candidates };
}
export function initialRosterSelection(result) {
  return result.matchType === 'SINGLE' ? result.candidates[0].rosterEntryId : '';
}
export function selectedRosterCandidate(result, id) {
  return result?.candidates.find(c => c.rosterEntryId === id) ?? null;
}

export function rosterIssueRequest(result, selected) {
  if (!result || result.occupancyStatus !== 'VACANT') throw new Error('INVALID_RESPONSE');
  const candidate = selectedRosterCandidate(result, selected);
  if (selected && !candidate) throw new Error('INVALID_RESPONSE');
  const body = { expectedOccupancyVersion: result.occupancyVersion, expectedOccupancyStatus: 'VACANT', profileSource: candidate ? 'ROSTER' : 'NONE' };
  if (candidate) { body.rosterVersion = result.rosterVersion; body.rosterEntryId = candidate.rosterEntryId; }
  return body;
}
export function reissueRequest(row) {
  const version = typeof row.occupancy_version === 'number' && Number.isSafeInteger(row.occupancy_version) ? String(row.occupancy_version) : row.occupancy_version;
  if (row.occupancy_status !== 'PENDING_ACTIVATION' || !decimal(version, versionPattern) || version === '0') throw new Error('INVALID_RESPONSE');
  return { expectedOccupancyVersion: version, expectedOccupancyStatus: 'PENDING_ACTIVATION' };
}

export function manualIssueRequest(result, name, contact) {
  if (!result || result.occupancyStatus !== 'VACANT' || result.matchType !== 'NONE' || result.candidateCount !== 0 || result.candidates?.length !== 0 || !decimal(result.occupancyVersion, versionPattern)) throw new Error('INVALID_RESPONSE');
  if (typeof name !== 'string' || typeof contact !== 'string') throw new Error('INVALID_INPUT');
  name = name.trim(); contact = contact.trim();
  if ((!name && !contact) || name.length > 100 || /[\u0000-\u001f\u007f-\u009f]/u.test(name) || contact.length > 30) throw new Error('INVALID_INPUT');
  if (contact) {
    if (!/^[0-9+ ()-]{9,30}$/.test(contact)) throw new Error('INVALID_INPUT');
    let digits = contact.replace(/[^0-9]/g, '');
    if (contact.startsWith('+') && digits.startsWith('82')) digits = '0' + digits.slice(2);
    if (!/^01[016789][0-9]{7,8}$/.test(digits)) throw new Error('INVALID_INPUT');
    contact = digits;
  }
  return {expectedOccupancyVersion: result.occupancyVersion, expectedOccupancyStatus:'VACANT', profileSource:'MANUAL', manualName:name || null, manualContact:contact || null};
}
