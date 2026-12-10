// Preferences are hints, never authorization. Empty string means explicit deselection.
const prefix = 'fixops:scope:v1:';
export function validId(value) {
  return (typeof value === 'string' || typeof value === 'number') && /^[1-9][0-9]{0,19}$/.test(String(value));
}
function key(userId, scope, orgId) {
  if (!validId(userId)) return null;
  if (scope === 'organization') return `${prefix}${userId}:org`;
  if (scope === 'complex' && validId(orgId)) return `${prefix}${userId}:complex:${orgId}`;
  return null;
}
export function readPreference(userId, scope, orgId, storage) {
  const k = key(userId, scope, orgId);
  if (!k) return null;
  try {
    const value = (storage ?? globalThis.localStorage).getItem(k);
    return value === '' || validId(value) ? value : null;
  } catch { return null; }
}
export function writePreference(userId, scope, orgId, value, storage) {
  const k = key(userId, scope, orgId);
  if (!k || !(value === '' || validId(value))) return;
  try { (storage ?? globalThis.localStorage).setItem(k, String(value)); } catch { /* optional storage */ }
}
export function resolveSelection(preference, items, idField = 'id') {
  if (!Array.isArray(items)) return null;
  if (preference === '') return null;
  if (preference != null) return items.find(x => validId(x?.[idField]) && String(x[idField]) === String(preference)) ?? null;
  return items.length === 1 && validId(items[0]?.[idField]) ? items[0] : null;
}

// Keep only a previously validated selection during a same-scope list refresh.
// Initial loading and failed authorization reads cannot grant a scope.
export function resolveRefreshingComplex(preference, result) {
  if (!result || result.error) return null;
  if (result.loading && !validId(preference)) return null;
  return resolveSelection(preference, result.items);
}
