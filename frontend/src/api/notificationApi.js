import api, { unwrap } from "./client";
import { parseCount, parsePage, scopeParams, validId } from "./notificationPolicy.mjs";
import { historyParams, parseRead, parseReadAll, validateCursorPage } from "./notificationHistory.mjs";
const base="/members/me/notifications";
const joinBase=`${base}/organization`;
export async function joinNotificationCount(_org,_complex,signal){return parseCount(unwrap(await api.get(`${joinBase}/unread-count`,{signal})));}
export async function joinNotificationList(_org,_complex,signal,options={}){return validateCursorPage(parsePage(unwrap(await api.get(joinBase,{params:historyParams(options),signal}))),options.before??null);}
export async function joinNotificationRead(_org,_complex,id,signal){if(!validId(id))throw new Error("INVALID_INPUT");return parseRead(unwrap(await api.patch(`${joinBase}/${id}/read`,null,{signal})),String(id));}
export async function joinNotificationReadAll(_org,_complex,signal){return parseReadAll(unwrap(await api.patch(`${joinBase}/read-all`,null,{signal})));}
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
