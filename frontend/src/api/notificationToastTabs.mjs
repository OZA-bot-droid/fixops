import { validId } from "./notificationPolicy.mjs";

// One bounded receipt per scope. Web Locks serialize the read/write across tabs.
// Without Web Locks/storage, prefer delivery over silently dropping a notice.
export function notificationToastScope({user,organizationId,membershipId,role,kind,complexId}) {
  return JSON.stringify([String(user.id),user.accountType ?? "PERSONAL",
    user.occupancyVersion == null ? null : String(user.occupancyVersion),
    user.householdScope?.locationId == null ? null : String(user.householdScope.locationId),
    String(organizationId),String(membershipId),role,kind,complexId == null ? null : String(complexId)]);
}
export async function claimNotificationToast({scope,id,current,locks,storage,now=Date.now}) {
  if(!current() || !validId(id))return false;
  if(!locks?.request || !storage)return current();
  const key="fixops:notification-toast:v1:"+scope;
  const ttl=24*60*60*1000;
  try {
    return await locks.request(key,{mode:"exclusive"},()=>{
      if(!current())return false;
      const time=now();
      let state;
      try { state=JSON.parse(storage.getItem(key)??"null"); } catch { state=null; }
      const receipts=Array.isArray(state?.receipts)?state.receipts.filter(r=>Array.isArray(r)&&validId(r[0])&&Number.isFinite(r[1])&&r[1]<=time&&time-r[1]<ttl):[];
      if(receipts.some(r=>String(r[0])===String(id)))return false;
      receipts.push([String(id),time]);
      storage.setItem(key,JSON.stringify({receipts:receipts.slice(-64)}));
      return true;
    });
  } catch { return current(); }
}
export function browserToastStorage() {
  try {return globalThis.localStorage;} catch {return null;}
}
