// Shared inventory tab admission and action policy.
export function inventoryTabKeys(scope) {
  if (scope?.activeOrganizationId == null) return [];
  if (scope.activeRole === "TECHNICIAN") return ["use","request","usages"];
  if (scope.activeRole !== "ADMIN" || scope.adminPermissionsLoading || scope.adminPermissionsError
      || typeof scope.hasAdminPermission !== "function") return [];
  const has = code => scope.hasAdminPermission(code);
  const keys = [];
  // Existing screens still perform these auxiliary reads and writes.
  if (has("PART_READ")) keys.push("list");
  if (partCapabilities(scope).modes.length) keys.push("receive");
  const usage=usageCapabilities(scope);
  if (usage.read || usage.write) keys.push("usage");
  if (has("STOCK_READ")) keys.push("history");
  const requests=requestCapabilities(scope);
  if (requests.read) keys.push("requests");
  if (requests.write) keys.push("request");
  return keys;
}
export const canAccessInventory = scope => inventoryTabKeys(scope).length > 0;

export function partCapabilities(scope) {
  const enabled = scope?.activeOrganizationId != null && scope.activeRole === "ADMIN"
    && !scope.adminPermissionsLoading && !scope.adminPermissionsError
    && typeof scope.hasAdminPermission === "function";
  const has = code => Boolean(enabled && scope.hasAdminPermission(code));
  const read=has("PART_READ"), write=has("PART_WRITE"), stock=has("STOCK_WRITE"),
    history=has("STOCK_READ"), requests=has("PART_REQUEST_READ");
  const modes=[];
  if(write)modes.push("new");
  if(read&&(write||stock))modes.push("existing");
  return {read,write,stock,history,requests,modes};
}
export function canSavePartForm(c, {mode,quantity,changes=false,requestLinked=false}) {
  if(!c.modes.includes(mode)||!Number.isInteger(quantity)||quantity<0)return false;
  if(quantity>0&&!c.stock)return false;
  if(changes&&!c.write)return false;
  if(requestLinked&&(!c.requests||!c.stock||quantity<=0))return false;
  return mode==="new" ? c.write : quantity>0||changes;
}

export function usageCapabilities(scope) {
  const part=partCapabilities(scope);
  const technician=scope?.activeRole==="TECHNICIAN" && scope.activeOrganizationId!=null;
  const admin=scope?.activeRole==="ADMIN" && scope.activeOrganizationId!=null;
  const workOrders=technician || Boolean(admin && !scope.adminPermissionsLoading && !scope.adminPermissionsError
    && typeof scope.hasAdminPermission==="function"
    && (scope.activeOrganizationKind==="FACTORY" || scope.activeComplexId!=null)
    && scope.hasAdminPermission("WORKORDER_READ",scope.activeOrganizationKind==="FACTORY"?null:scope.activeComplexId??null));
  return {read:technician||part.history,write:technician||(part.read&&part.stock),workOrders,returnOwn:technician};
}
export function canReturnOwnUsage(usage,memberId,capabilities) {
  return Boolean(capabilities?.returnOwn && memberId!=null && usage?.usedById!=null
    && String(memberId)===String(usage.usedById) && Number.isSafeInteger(Number(usage.returnable)) && Number(usage.returnable)>0);
}

export function requestCapabilities(scope) {
  const part=partCapabilities(scope);
  const technician=scope?.activeRole==="TECHNICIAN" && scope.activeOrganizationId!=null;
  const enabled=scope?.activeRole==="ADMIN" && scope.activeOrganizationId!=null
    && !scope.adminPermissionsLoading && !scope.adminPermissionsError
    && typeof scope.hasAdminPermission==="function";
  const has=code=>Boolean(enabled&&scope.hasAdminPermission(code));
  return {read:technician||part.requests,write:technician||has("PART_REQUEST_WRITE"),
    partRead:technician||part.read,partWrite:part.write,stockWrite:part.stock,
    approve:has("PART_REQUEST_APPROVE"),technician};
}
export function requiresPartChange(r) {
  return r?.requestType==="REACTIVATE" ||
    (r?.requestType==="STOCK" && r.partId!=null && r.quantity===0);
}
export function canDecideRequest(c,r,approve) {
  if(!c.read||!c.approve||!r||!["STOCK","REACTIVATE"].includes(r.requestType))return false;
  if(approve)return r.status==="REQUESTED" && (!requiresPartChange(r)||c.partWrite);
  return r.status==="REQUESTED" || (r.status==="APPROVED" && r.requestType==="STOCK" && r.quantity>0 && !r.receivedAt);
}
export function canReceiveRequest(c,r) {
  return Boolean(c.read&&c.stockWrite&&r?.status==="APPROVED"&&r.requestType==="STOCK"
    && r.quantity>0&&!r.receivedAt&&(r.partId!=null?c.partRead:c.partWrite));
}
