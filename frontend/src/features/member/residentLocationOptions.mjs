// Match InternalUnitController.resolve: exact code, active UNIT -> BUILDING -> COMPLEX.
export function residentLocationOptions(rows, organizationId, complexId) {
  if (!Array.isArray(rows) || !organizationId || !complexId) throw new Error('INVALID_LOCATION_SCOPE');
  const scoped = rows.filter(r => r && String(r.organizationId) === String(organizationId) && String(r.complexId) === String(complexId));
  const byId = new Map();
  for (const r of scoped) {
    if (r.id == null || byId.has(String(r.id))) throw new Error('INVALID_LOCATION_RESPONSE');
    byId.set(String(r.id), r);
  }
  const validCode = c => typeof c === 'string' && c.trim() === c && c.length > 0 && c.length <= 40;
  const active = (r,t) => r?.locationType === t && r.status === 'ACTIVE';
  const candidates = [];
  for (const u of scoped) {
    if (!active(u,'UNIT') || !validCode(u.code)) continue;
    const b = byId.get(String(u.parentId));
    if (!active(b,'BUILDING') || !validCode(b.code)) continue;
    const root = byId.get(String(b.parentId));
    if (!active(root,'COMPLEX')) continue;
    candidates.push({b,u});
  }
  const counts = new Map();
  const pair = ({b,u}) => JSON.stringify([b.code,u.code]);
  for (const c of candidates) counts.set(pair(c),(counts.get(pair(c)) || 0)+1);
  const groups = new Map();
  let ambiguous = 0;
  for (const c of candidates) {
    if (counts.get(pair(c)) !== 1) { ambiguous++; continue; }
    const {b,u} = c, id = String(b.id);
    if (!groups.has(id)) groups.set(id,{value:id,code:b.code,label:b.name || b.code,description:b.code,units:[]});
    groups.get(id).units.push({value:String(u.id),code:u.code,label:u.name || u.code,description:u.code});
  }
  const cmp = (a,b) => a.code.localeCompare(b.code,'ko',{numeric:true}) || a.value.localeCompare(b.value);
  const buildings = [...groups.values()].sort(cmp);
  for (const b of buildings) b.units.sort(cmp);
  return {buildings,ambiguous};
}
