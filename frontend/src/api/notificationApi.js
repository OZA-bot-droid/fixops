import api, { unwrap } from "./client";
import { parseCount, parsePage, scopeParams, validId } from "./notificationPolicy.mjs";
import { historyParams, parseRead, parseReadAll, validateCursorPage } from "./notificationHistory.mjs";
const base="/members/me/notifications";
export async function notificationCount(organizationId,complexId,signal){
  return parseCount(unwrap(await api.get(`${base}/unread-count`,{params:scopeParams(organizationId,complexId),signal})));
}
export async function notificationList(organizationId,complexId,signal,options={}){
  const params={...scopeParams(organizationId,complexId),...historyParams(options)};
  return validateCursorPage(parsePage(unwrap(await api.get(base,{params,signal}))),options.before??null);
}
export async function notificationRead(organizationId,complexId,id,signal){
  if(!validId(id))throw new Error("INVALID_INPUT");
  return parseRead(unwrap(await api.patch(`${base}/${id}/read`,null,{params:scopeParams(organizationId,complexId),signal})),String(id));
}
export async function notificationReadAll(organizationId,complexId,signal){
  return parseReadAll(unwrap(await api.patch(`${base}/read-all`,null,{params:scopeParams(organizationId,complexId),signal})));
}
