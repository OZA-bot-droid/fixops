// Presentation only; all resource access remains enforced by the backend.
const labels=Object.freeze({
  ORGANIZATION_REQUESTED:["새로운 조직 개설 신청","조직"],
  ORGANIZATION_APPROVED:["조직 개설 승인","조직"],
  ORGANIZATION_REJECTED:["조직 개설 반려","조직"],
  MEMBER_JOIN_DECIDED:["조직 가입 심사 결과","가입 신청"],
  ASSET_REGISTERED:["새로운 설비 등록","설비"],
  INVENTORY_REQUESTED:["새로운 부품 요청","부품 요청"],
  INVENTORY_REQUEST_DECIDED:["부품 요청 심사 결과","부품 요청"],
  BOOKING_CONFIRMED:["방문 예약 확정","예약"],
  AI_DOCUMENT_INDEXED:["AI 문서 색인 완료","문서"],
});
export function v4EventTitle(type){return Object.hasOwn(labels,type)?labels[type][0]:null;}
// Only backend-authorized display metadata is rendered. IDs remain internal.
export function notificationResourceLabel(type,id,resourceName){
  if(typeof resourceName!=="string"||resourceName.length>500||/[\u0000-\u001f\u007f]/u.test(resourceName))return "";
  return resourceName.trim();
}
// Exact domain grants; backend still decides current inbox visibility.
export function delegatedNotificationAccess(hasPermission,complexId){
  return typeof hasPermission==="function"&&(["REPORT_READ","ASSET_READ","BOOKING_READ","AI_DOCUMENT_READ"].some(code=>hasPermission(code,complexId??null)===true)||hasPermission("PART_REQUEST_READ",null)===true);
}
// The existing Asset route enforces its own permission guard. Do not invent detail URLs.
export function assetNotificationLink(type,role){
  if(type==="BOOKING_CONFIRMED"&&["ADMIN","TECHNICIAN","USER"].includes(role))return "/booking";
  if(!["ADMIN","TECHNICIAN"].includes(role))return null;
  if(type==="ASSET_REGISTERED")return "/asset";
  if(type==="AI_DOCUMENT_INDEXED"&&role==="ADMIN")return "/ai";
  if(["INVENTORY_REQUESTED","INVENTORY_REQUEST_DECIDED"].includes(type))return `/inventory?tab=${role==="ADMIN"?"requests":"request"}`;
  return null;
}
