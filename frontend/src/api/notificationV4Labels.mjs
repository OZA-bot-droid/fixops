// Presentation only. Never use an event label as an authorization decision.
const labels=Object.freeze({
  ORGANIZATION_REQUESTED: ['새로운 조직 개설 신청','조직'],
  ORGANIZATION_APPROVED: ['조직 개설 승인','조직'],
  ORGANIZATION_REJECTED: ['조직 개설 반려','조직'],
  MEMBER_JOIN_DECIDED: ['조직 가입 심사 결과','가입 신청'],
  ASSET_REGISTERED: ['새로운 설비 등록','설비'],
  INVENTORY_REQUESTED: ['새로운 부품 요청','부품 요청'],
  INVENTORY_REQUEST_DECIDED: ['부품 요청 심사 결과','부품 요청'],
  BOOKING_CONFIRMED: ['방문 예약 확정','예약'],
  AI_DOCUMENT_INDEXED: ['AI 문서 색인 완료','문서'],
});
export function v4EventTitle(type){return Object.hasOwn(labels,type)?labels[type][0]:null;}
export function notificationResourceLabel(type,id){
  const label=Object.hasOwn(labels,type)?labels[type][1]:'업무';
  return `${label} #${id}`;
}
