import { useRef, useState } from "react";
import { Alert, Button } from "../../components/ui";
import { canAcknowledgeOutcome } from "../../api/errorFeedback.mjs";
import { createOutcomeGate } from "./mutationOutcome.mjs";

export function useMutationOutcome() {
  const gate = useRef(null);
  if (!gate.current) gate.current = createOutcomeGate();
  const [blocked, setBlocked] = useState(false);
  return {
    blocked,
    isBlocked: gate.current.isBlocked,
    markUnknown() { gate.current.markUnknown(); setBlocked(true); },
    acknowledge() { gate.current.acknowledge(); setBlocked(false); },
  };
}
export default function MutationOutcomeNotice({ outcome, busy, check, lookupError = false }) {
  // Remount the confirmation controls on each new blocked interval.
  if (!outcome.blocked) return null;
  return <OutcomeConfirmation outcome={outcome} busy={busy} check={check} lookupError={lookupError}/>;
}
function OutcomeConfirmation({ outcome, busy, check, lookupError }) {
  const [confirmed, setConfirmed] = useState(false);
  const allowed = canAcknowledgeOutcome({blocked:outcome.blocked,busy,confirmed,lookupError});
  return <Alert tone="error">
    <div className="grid gap-2">
      <p className="font-semibold">처리 결과를 확인할 수 없습니다.</p>
      <p>서버에서 이미 처리되었을 수 있어 다시 제출하지 않습니다. {check}</p>
      <p>반영 여부를 확인하지 못했다면 잠금을 해제하지 마세요.</p>
      {lookupError && <p>조회에 실패했습니다. 목록을 다시 조회한 후 결과를 확인해 주세요.</p>}
      <label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={confirmed} disabled={busy||!!lookupError} onChange={e=>setConfirmed(e.target.checked)}/> 기존 기록에서 요청 결과를 확인했습니다.</label>
      <Button type="button" variant="secondary" disabled={!allowed} onClick={()=>{if(allowed)outcome.acknowledge();}}>결과 확인 완료 · 잠금 해제</Button>
    </div>
  </Alert>;
}
