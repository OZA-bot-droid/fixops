import {v4EventTitle,delegatedNotificationAccess,notificationResourceLabel} from "./notificationV4Presentation.mjs";
const idPattern = /^[1-9][0-9]{0,18}$/;
export function validId(value) {
  return (typeof value === "string" || (typeof value === "number" && Number.isSafeInteger(value))) && idPattern.test(String(value)) && BigInt(value) <= 9223372036854775807n;
}
export function scopeParams(organizationId, complexId) {
  if (!validId(organizationId) || (complexId != null && !validId(complexId))) throw new Error("INVALID_SCOPE");
  return {organizationId: String(organizationId), ...(complexId == null ? {} : {complexId: String(complexId)})};
}
export function canShowNotifications({user, organizationId, membershipId, role, kind, complexId, adminKind, adminPermissionsLoading, adminPermissionsError, hasAdminPermission}) {
  if (user?.accountType === "HOUSEHOLD") {
    const h=user.householdScope;
    return user.platformAdmin===false && user.mustChangePassword===false && validId(user.id) && validId(user.occupancyVersion) && validId(membershipId) && role==="USER" && kind==="BUILDING" && validId(organizationId) && validId(complexId) && validId(h?.locationId) && String(h.organizationId)===String(organizationId) && String(h.complexId)===String(complexId) && Array.isArray(user.memberships) && user.memberships.length===1 && String(user.memberships[0]?.membershipId)===String(membershipId) && String(user.memberships[0]?.organizationId)===String(organizationId) && user.memberships[0]?.role==="USER" && user.memberships[0]?.organizationKind==="BUILDING";
  }
  if (user?.accountType != null && user.accountType !== "PERSONAL") return false;
  if (role === "ADMIN" && (adminPermissionsLoading !== false || adminPermissionsError ||
      !(adminKind === "OWNER" || (adminKind === "DELEGATED" && delegatedNotificationAccess(hasAdminPermission,complexId))))) return false;
  return !!user && user.platformAdmin !== true && user.emailVerified === true && validId(user.id) && validId(organizationId) && validId(membershipId) && ["ADMIN","TECHNICIAN","USER"].includes(role) && ((kind === "BUILDING" && validId(complexId)) || (kind === "FACTORY" && complexId == null));
}
export function parseCount(data) {
  if (!Number.isSafeInteger(data?.count) || data.count < 0) throw new Error("INVALID_RESPONSE");
  return data.count;
}
export function parsePage(data) {
  if (!Array.isArray(data?.items) || data.items.length > 20 || !Object.hasOwn(data, "nextCursor") || (data.nextCursor !== null && !validId(data.nextCursor))) throw new Error("INVALID_RESPONSE");
  const seen = new Set();
  for (const row of data.items) {
    if (!row || typeof row.id !== "string" || !validId(row.id) || seen.has(row.id) || typeof row.resource_id !== "string" || !validId(row.resource_id) || typeof row.event_type !== "string" || !Object.hasOwn(row, "read_at") || !Object.hasOwn(row, "created_at")) throw new Error("INVALID_RESPONSE");
    seen.add(row.id);
  }
  // Optional metadata is fail-soft; never drop an authorized inbox page for a bad name.
  return {...data,items:data.items.map(row=>Object.hasOwn(row,"resource_name")
    ? {...row,resource_name:notificationResourceLabel(row.event_type,row.resource_id,row.resource_name)||null}
    : row)};
}
const titles = {WORK_ORDER_REPORTED:"새로운 고장 신고", WORK_ORDER_ASSIGNED:"작업지시 배정", WORK_ORDER_COMPLETED:"작업 완료"};
export function eventTitle(type) {return Object.hasOwn(titles,type) ? titles[type] : (v4EventTitle(type)??"업무 알림");}
export function retryDelay(error, failures) {
  const status = error?.response?.status;
  const base = [401,429].includes(status) ? 60000 : Math.min(60000, 2000 * 2 ** Math.min(5, Math.max(0, failures-1)));
  const header = error?.response?.headers?.["retry-after"];
  const seconds = Number(header);
  const server = header != null && Number.isFinite(seconds) && seconds >= 0 ? seconds*1000 : 0;
  return Math.max(base, Math.min(300000,server));
}
export function abortableDelay(ms, signal) {
  return new Promise(resolve => {
    if (signal.aborted) return resolve();
    const done=()=>{clearTimeout(timer);signal.removeEventListener("abort",done);resolve();};
    const timer=setTimeout(done,ms);
    signal.addEventListener("abort",done,{once:true});
  });
}
// One sequential loop; reconcile after both changed=true and changed=false.
export async function runNotificationLoop({signal, current, readCount, wait, onCount, onError, delay=abortableDelay}) {
  let failures=0, changed=true, quietCycles=0;
  const alive=()=>!signal.aborted && current();
  while(alive()) {
    try {
      const reconcile=changed || quietCycles>=3;
      const count=await readCount(signal,{reconcile});
      if(reconcile)quietCycles=0;
      if(!alive())return;
      onCount(count,{reconcile});
      if(!alive())return;
      changed=await wait(signal);
      if(!changed)quietCycles++;
      if(!alive())return;
      failures=0;
      // Avoid hot looping on bursts or unusually fast wait responses.
      await delay(2000,signal);
    } catch(error) {
      if(!alive())return;
      changed=true;
      onError(error);
      if(error?.message==="AUTH_STATE_CHANGED")return;
      await delay(retryDelay(error,++failures),signal);
    }
  }
}

// The first successful snapshot is a baseline, not a live event.
// Persisted notification IDs are strings to preserve PostgreSQL BIGINT precision.
export function reconcileNotificationToasts(previous, items, limit = 3) {
  const newest = items.length ? BigInt(items[0].id) : 0n;
  const cursor = previous === null || newest > previous ? newest : previous;
  const fresh = previous === null ? [] : items.filter(row => row.read_at == null && BigInt(row.id) > previous).reverse().slice(-limit);
  return { cursor, fresh };
}

export function toastProviderScope({user,organizationId,membershipId,role,kind,complexId,notificationAllowed}) {
  const id=value=>value==null?null:String(value);
  return JSON.stringify([id(user?.id),user?.accountType??"PERSONAL",id(user?.occupancyVersion),id(user?.householdScope?.locationId),id(organizationId),id(membershipId),role??null,kind??null,id(complexId),notificationAllowed===true]);
}
