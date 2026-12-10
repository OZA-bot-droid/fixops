import { validId } from "../../api/notificationPolicy.mjs";

// Report creation is a one-time event per report ID. Assignment is repeatable
// and must not be correlated without an immutable operation/event identifier.
export function reportCreatedToastKey(type,id) {
  return type==="WORK_ORDER_REPORTED" && validId(id) ? "report-created:"+String(id) : null;
}
export function createToastCorrelation({now=Date.now,ttl=120000,limit=128}={}) {
  const seen=new Map();
  return function accept(key) {
    if(typeof key!=="string" || !key)return true;
    const time=now();
    for(const [k,at] of seen)if(time-at>=ttl || time<at)seen.delete(k);
    if(seen.has(key))return false;
    seen.set(key,time);
    while(seen.size>limit)seen.delete(seen.keys().next().value);
    return true;
  };
}
