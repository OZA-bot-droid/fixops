// Presentation only; all resource access remains enforced by the backend.
const labels=Object.freeze({
  MEMBER_JOIN_DECIDED:["조직 가입 심사 결과","가입 신청"],
  ASSET_REGISTERED:["새로운 설비 등록","설비"],
  INVENTORY_REQUESTED:["새로운 부품 요청","부품 요청"],
  INVENTORY_REQUEST_DECIDED:["부품 요청 심사 결과","부품 요청"],
  BOOKING_CONFIRMED:["방문 예약 확정","예약"],
  AI_DOCUMENT_INDEXED:["AI 문서 색인 완료","문서"],
});
export function v4EventTitle(type){return Object.hasOwn(labels,type)?labels[type][0]:null;}
export function notificationResourceLabel(type,id){return `${Object.hasOwn(labels,type)?labels[type][1]:"업무"} #${id}`;}
// Only the currently integrated Asset read path is eligible for expanded bell access.
export function delegatedNotificationAccess(hasPermission,complexId){
  return typeof hasPermission==="function"&&["REPORT_READ","ASSET_READ"].some(code=>hasPermission(code,complexId??null)===true);
}
// The existing Asset route enforces its own permission guard. Do not invent detail URLs.
export function assetNotificationLink(type,role){
  return type==="ASSET_REGISTERED"&&["ADMIN","TECHNICIAN"].includes(role)?"/asset":null;
}
