import {allowsAdminOperation} from "./businessPermissionPolicy.mjs";
export function allowsStatisticsAudit(scope){
 return scope?.adminKind==="OWNER"&&allowsAdminOperation(scope,"STATISTICS_READ");
}
const id=v=>typeof v==="string"&&/^[1-9][0-9]{0,18}$/.test(v)&&BigInt(v)<=9223372036854775807n;
export function validateStatisticsAuditPage(v,org,complex,before=null,limit=50){
 if(!v||v.organizationId!==String(org)||v.complexId!==(complex==null?null:String(complex))||!Array.isArray(v.items)||v.items.length>limit||!(v.nextBeforeId===null||id(v.nextBeforeId))||!(before===null||id(before)))throw Error("INVALID_RESPONSE");
 let previous=before;
 for(const x of v.items){
  if(!x||!id(x.id)||(previous!==null&&BigInt(x.id)>=BigInt(previous))||!(x.actorId===null||id(x.actorId))||!(x.membershipId===null||id(x.membershipId))||!Number.isInteger(x.requestedDays)||!["SUCCESS","FAILED"].includes(x.outcome)||typeof x.occurredAt!=="string"||!Number.isFinite(Date.parse(x.occurredAt))||!(x.failureType===null||typeof x.failureType==="string"&&/^[A-Za-z0-9_$]{1,80}$/.test(x.failureType)))throw Error("INVALID_RESPONSE");
  if(x.actorName!=null&&(x.actorId===null||typeof x.actorName!=="string"||!x.actorName.trim()))throw Error("INVALID_RESPONSE");
  if(x.outcome==="SUCCESS"&&(!id(x.actorId)||!id(x.membershipId)||x.failureType!==null||![7,30,90].includes(x.requestedDays)))throw Error("INVALID_RESPONSE");
  if(x.outcome==="FAILED"&&x.failureType===null)throw Error("INVALID_RESPONSE");
  previous=x.id;
 }
 if(v.nextBeforeId!==null&&(v.items.length!==limit||v.nextBeforeId!==previous))throw Error("INVALID_RESPONSE");
 return v;
}
