import api, { unwrap } from "./client";
import { parseCount, parsePage, scopeParams } from "./notificationPolicy.mjs";
const base="/members/me/notifications";
export async function notificationCount(organizationId,complexId,signal){
  return parseCount(unwrap(await api.get(`${base}/unread-count`,{params:scopeParams(organizationId,complexId),signal})));
}
export async function notificationList(organizationId,complexId,signal){
  return parsePage(unwrap(await api.get(base,{params:{...scopeParams(organizationId,complexId),size:20},signal})));
}
