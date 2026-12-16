import { eventTitle } from './notificationPolicy.mjs';
import { notificationResourceLabel } from './notificationV4Presentation.mjs';
import { reportCreatedToastKey } from '../components/ui/toastCorrelation.mjs';

// Only coalesce asset registration within one authorized, claimed snapshot.
// All other event types retain their existing correlation semantics.
export function notificationToastGroups(rows) {
  const assets = rows.filter(row => row.event_type === 'ASSET_REGISTERED');
  let emitted = false;
  return rows.flatMap(row => {
    if (row.event_type === 'ASSET_REGISTERED' && assets.length > 1) {
      if (emitted) return [];
      emitted = true;
      return [{ message: `신규 설비 ${assets.length}건이 등록되었습니다.`, options: {tone:'info'} }];
    }
    const title = `${eventTitle(row.event_type)}${row.event_type==="MEMBER_JOIN_DECIDED"?(row.decision==="APPROVED"?" (승인)":row.decision==="REJECTED"?" (반려)":""):""}`;
    const name = notificationResourceLabel(row.event_type,row.resource_id,row.resource_name);
    return [{message: [title,name].filter(Boolean).join(" · "),
      options:{tone:'info', correlationKey:reportCreatedToastKey(row.event_type,row.resource_id)}}];
  });
}
