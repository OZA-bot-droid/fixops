// Exact scope, no role-based or owner wildcard grants.
const id = value => typeof value === "string" && /^[1-9][0-9]*$/.test(value);
const code = value => typeof value === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(value);
export function validateAdminPermissions(value, scope) {
  if (!value || !scope || !id(value.organizationId) || !id(value.membershipId)
    || value.organizationId !== String(scope.organizationId)
    || value.membershipId !== String(scope.membershipId)
    || value.organizationKind !== scope.organizationKind
    || !["BUILDING","FACTORY"].includes(value.organizationKind)
    || !["OWNER","DELEGATED"].includes(value.adminKind) || !Array.isArray(value.permissions))
    throw new Error("INVALID_ADMIN_PERMISSIONS");
  const seen = new Set();
  const permissions = value.permissions.map(grant => {
    if (!grant || !code(grant.code) || (grant.complexId !== null
      && (!id(grant.complexId) || value.organizationKind !== "BUILDING")))
      throw new Error("INVALID_ADMIN_PERMISSIONS");
    const key = JSON.stringify([grant.complexId,grant.code]);
    if (seen.has(key)) throw new Error("INVALID_ADMIN_PERMISSIONS");
    seen.add(key);
    return Object.freeze({complexId:grant.complexId,code:grant.code});
  });
  return Object.freeze({...value,permissions:Object.freeze(permissions)});
}
export function hasAdminPermission(snapshot, permission, complexId = null) {
  if (!snapshot || !code(permission) || !Array.isArray(snapshot.permissions)) return false;
  const scope = complexId === null ? null : String(complexId);
  return snapshot.permissions.some(grant => grant.code === permission && grant.complexId === scope);
}

export function adminPermissionScopeKey(active) {
  if(active?.role!=="ADMIN" || active.organizationId==null || active.membershipId==null
    || !["BUILDING","FACTORY"].includes(active.organizationKind))return null;
  return JSON.stringify([String(active.organizationId),String(active.membershipId),active.organizationKind]);
}
export function currentAdminPermissionState(state,key,revision) {
  if(key===null)return {snapshot:null,loading:false,error:""};
  if(state?.key!==key||state?.revision!==revision)return {snapshot:null,loading:true,error:""};
  return {snapshot:state.loading||state.error?null:state.snapshot,loading:state.loading,error:state.error,revalidating:state.revalidating===true};
}

export const ADMIN_PERMISSION_RECHECK_MS = 30_000;
export function canRecheckAdminPermissions(last, now, visibility) {
  return visibility==="visible" && (last===null || now-last>=ADMIN_PERMISSION_RECHECK_MS);
}
// Only a validated snapshot of the same scope may survive a background check.
// Explicit retry and initial load retain the original fail-closed semantics.
export function beginAdminPermissionCheck(previous,key,revision,background) {
  const current=currentAdminPermissionState(previous,key,revision);
  const snapshot=background && !current.loading && !current.error ? current.snapshot : null;
  return {key,revision,snapshot,loading:!snapshot,error:"",revalidating:!!snapshot};
}
export function sameAdminPermissions(a,b) {
  if(!a||!b||a.organizationId!==b.organizationId||a.membershipId!==b.membershipId||
     a.organizationKind!==b.organizationKind||a.adminKind!==b.adminKind||
     a.permissions.length!==b.permissions.length) return false;
  return a.permissions.every(grant=>hasAdminPermission(b,grant.code,grant.complexId));
}
