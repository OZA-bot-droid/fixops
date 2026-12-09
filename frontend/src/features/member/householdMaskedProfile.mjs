export function parseMaskedProfile(raw,id,version){
  if(!raw||raw.memberId!==id||raw.occupancyVersion!==version||!['NONE','MANUAL','ROSTER'].includes(raw.profileSource)||
    !(raw.maskedName===null||raw.maskedName==='***')||!(raw.maskedContact===null||(typeof raw.maskedContact==='string'&&/^\*\*\*-\*\*\*\*-\d{4}$/.test(raw.maskedContact)))||
    (raw.profileSource==='NONE'&&(raw.maskedName!==null||raw.maskedContact!==null))||
    (raw.profileSource==='ROSTER'&&(raw.maskedName===null||raw.maskedContact===null))||
    (raw.profileSource==='MANUAL'&&raw.maskedName===null&&raw.maskedContact===null))throw new Error('INVALID_RESPONSE');
  return {profileSource:raw.profileSource,maskedName:raw.maskedName,maskedContact:raw.maskedContact};
}
