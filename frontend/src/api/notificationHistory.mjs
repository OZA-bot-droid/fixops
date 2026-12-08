import { validId } from "./notificationPolicy.mjs";
export function historyParams({before=null, unreadOnly=false}={}){
  if(typeof unreadOnly!=="boolean" || (before!==null&&!validId(before)))throw new Error("INVALID_INPUT");
  return {size:20,unreadOnly,...(before===null?{}:{before:String(before)})};
}
export function validateCursorPage(page,before=null){
  let last=before===null?null:BigInt(before);
  for(const row of page.items){
    const id=BigInt(row.id);
    if(last!==null&&id>=last)throw new Error("INVALID_RESPONSE");
    last=id;
  }
  if(page.nextCursor!==null&&(!page.items.length||String(last)!==String(page.nextCursor)))throw new Error("INVALID_RESPONSE");
  return page;
}
export function parseRead(data,id){
  if(data?.id!==id||data.read!==true)throw new Error("INVALID_RESPONSE");
  return data;
}
export function parseReadAll(data){
  if(!Number.isSafeInteger(data?.updated)||data.updated<0)throw new Error("INVALID_RESPONSE");
  return data.updated;
}
// Event producers are not wired yet. Route to the role-appropriate list, not an assumed resource ID.
export function workOrderLink(type,role){
  if(!["ADMIN","TECHNICIAN","USER"].includes(role))return null;
  if(!["WORK_ORDER_REPORTED","WORK_ORDER_ASSIGNED","WORK_ORDER_COMPLETED"].includes(type))return null;
  return `/workorder?tab=${role==="USER"||type==="WORK_ORDER_REPORTED"?"report":"order"}`;
}
