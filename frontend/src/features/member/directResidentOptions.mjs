const validCode = value => typeof value === 'string' && value.trim() === value && value.length > 0 && value.length <= 40;
const validId = value => Number.isSafeInteger(value) && value > 0;
const collator = new Intl.Collator('ko', { numeric: true, sensitivity: 'variant' });
export function groupDirectUnits(rows) {
  if (!Array.isArray(rows) || rows.length > 5000) throw new Error('INVALID_RESPONSE');
  const ids = new Set(), pairs = new Set(), groups = new Map();
  for (const row of rows) {
    if (!row || !validId(row.locationId) || !validCode(row.buildingNo) || !validCode(row.unitNo)) throw new Error('INVALID_RESPONSE');
    const pair = JSON.stringify([row.buildingNo, row.unitNo]);
    if (ids.has(row.locationId) || pairs.has(pair)) throw new Error('INVALID_RESPONSE');
    ids.add(row.locationId); pairs.add(pair);
    if (!groups.has(row.buildingNo)) groups.set(row.buildingNo, []);
    groups.get(row.buildingNo).push({ locationId: row.locationId, buildingNo: row.buildingNo, unitNo: row.unitNo });
  }
  return [...groups].sort(([a], [b]) => collator.compare(a, b)).map(([code, units]) => ({
    code, units: units.sort((a,b) => collator.compare(a.unitNo,b.unitNo)),
  }));
}
export function directApplicationPayload(complexId, groups, buildingNo, selectedId) {
  if (!validId(complexId)) return null;
  const unit = groups.find(b=>b.code===buildingNo)?.units.find(u=>String(u.locationId)===selectedId);
  return unit ? {complexId,locationId:unit.locationId,buildingNo:unit.buildingNo,unitNo:unit.unitNo} : null;
}
