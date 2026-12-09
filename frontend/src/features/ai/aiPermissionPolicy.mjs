// UI admission only. Server remains authoritative for live grants and resource ownership.
export function aiCapabilities(scope) {
  const none={chat:false,documentRead:false,documentWrite:false,bookingHint:false};
  if (!scope || scope.activeOrganizationId==null) return none;
  const kind=scope.activeOrganizationKind;
  const complex=scope.activeComplexId??null;
  if ((kind!=="FACTORY"&&kind!=="BUILDING") ||
      (kind==="FACTORY"&&complex!==null) || (kind==="BUILDING"&&complex===null)) return none;
  if(scope.activeRole==="TECHNICIAN") return {...none,chat:true,bookingHint:true};
  if(scope.activeRole!=="ADMIN"||scope.adminPermissionsLoading||scope.adminPermissionsError||
     typeof scope.hasAdminPermission!=="function") return none;
  const has=(code,id=null)=>scope.hasAdminPermission(code,id)===true;
  const chat=has("AI_CHAT",complex);
  // This modal requires list access; write alone does not imply read.
  const documentRead=chat&&has("AI_DOCUMENT_READ");
  return {chat,documentRead,documentWrite:documentRead&&has("AI_DOCUMENT_WRITE"),
          bookingHint:chat&&has("BOOKING_WRITE",complex)};
}
export const canAccessAI=scope=>aiCapabilities(scope).chat;
