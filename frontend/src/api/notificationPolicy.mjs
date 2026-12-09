const idPattern = /^[1-9][0-9]{0,18}$/;
export function validId(value) {
  return (typeof value === "string" || (typeof value === "number" && Number.isSafeInteger(value))) && idPattern.test(String(value)) && BigInt(value) <= 9223372036854775807n;
}
export function scopeParams(organizationId, complexId) {
  if (!validId(organizationId) || (complexId != null && !validId(complexId))) throw new Error("INVALID_SCOPE");
  return {organizationId: String(organizationId), ...(complexId == null ? {} : {complexId: String(complexId)})};
}
export function canShowNotifications({user, organizationId, membershipId, role, kind, complexId}) {
  if (user?.accountType === "HOUSEHOLD") {
    const h=user.householdScope;
    return user.platformAdmin===false && user.mustChangePassword===false && validId(user.id) && validId(user.occupancyVersion) && validId(membershipId) && role==="USER" && kind==="BUILDING" && validId(organizationId) && validId(complexId) && validId(h?.locationId) && String(h.organizationId)===String(organizationId) && String(h.complexId)===String(complexId) && Array.isArray(user.memberships) && user.memberships.length===1 && String(user.memberships[0]?.membershipId)===String(membershipId) && String(user.memberships[0]?.organizationId)===String(organizationId) && user.memberships[0]?.role==="USER" && user.memberships[0]?.organizationKind==="BUILDING";
  }
  if (user?.accountType != null && user.accountType !== "PERSONAL") return false;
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
  return data;
}
const titles = {WORK_ORDER_REPORTED:"새로운 고장 신고", WORK_ORDER_ASSIGNED:"작업지시 배정", WORK_ORDER_COMPLETED:"작업 완료"};
export function eventTitle(type) {return Object.hasOwn(titles,type) ? titles[type] : "업무 알림";}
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
  let failures=0;
  const alive=()=>!signal.aborted && current();
  while(alive()) {
    try {
      const count=await readCount(signal);
      if(!alive())return;
      onCount(count);
      if(!alive())return;
      await wait(signal);
      if(!alive())return;
      failures=0;
      // Avoid hot looping on bursts or unusually fast wait responses.
      await delay(2000,signal);
    } catch(error) {
      if(!alive())return;
      onError(error);
      if(error?.message==="AUTH_STATE_CHANGED")return;
      await delay(retryDelay(error,++failures),signal);
    }
  }
}
