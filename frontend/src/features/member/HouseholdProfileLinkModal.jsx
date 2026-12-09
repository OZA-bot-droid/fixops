import { useEffect, useId, useState } from "react";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { Alert, Button, Modal } from "../../components/ui";
import { householdId, parseRosterCandidates, initialRosterSelection } from "./householdRosterSelection.mjs";
import { profileLinkRequest } from "./householdProfileLink.mjs";
export default function HouseholdProfileLinkModal({base,target,busy,onClose,onLink,issueError}) {
  const group=useId();
  const [revision,setRevision]=useState(0), [data,setData]=useState(null), [error,setError]=useState("");
  const [loading,setLoading]=useState(true), [selected,setSelected]=useState(""), [confirmed,setConfirmed]=useState(false), [failed,setFailed]=useState(false);
  const memberId=target.member_id;
  useEffect(()=>{
    const controller=new AbortController();
    setLoading(true);setError("");setData(null);setSelected("");setConfirmed(false);setFailed(false);
    async function load(){try{
      const id=householdId(memberId);
      const result=parseRosterCandidates(unwrap(await api.get(`${base}/${id}/roster-candidates`,{signal:controller.signal})),id);
      if(!controller.signal.aborted){setData(result);setSelected(initialRosterSelection(result));setLoading(false);}
    }catch(e){if(!controller.signal.aborted){setError(explainError(e));setLoading(false);}}}
    load();return ()=>controller.abort();
  },[base,memberId,revision]);
  const stale=data&&(data.occupancyStatus!==target.occupancy_status||data.occupancyVersion!==String(target.occupancy_version));
  let body=null;
  try{body=profileLinkRequest(target,data,selected,confirmed);}catch{/* Not ready. */}
  const ready=!!body&&!busy&&!loading&&!failed&&!stale;
  return <Modal open title="입주자 명부 연결" description={`${target.building_no ?? ""} / ${target.unit_no ?? ""}`} onClose={onClose}
    footer={<><Button variant="secondary" disabled={busy} onClick={onClose}>닫기</Button><Button disabled={!ready} onClick={async()=>{if(ready && !await onLink(body))setFailed(true);}}>{busy?"연결 중…":"명부 연결"}</Button></>}>
    <div className="grid max-h-[60vh] gap-4 overflow-y-auto pr-1">
      <Alert>현재 입주 버전의 개인정보만 변경합니다. 로그인 정보와 활성화 코드는 유지되며 본인인증이나 입주 확인이 아닙니다.</Alert>
      {loading&&<p role="status">명부 조회 중…</p>}
      {error&&<Alert tone="error">{error}</Alert>}
      {failed&&<Alert tone="error">{issueError || "연결 결과를 확인할 수 없습니다."} 창을 닫고 세대 목록을 다시 확인해 주세요.</Alert>}
      {stale&&<Alert tone="warning">세대 상태가 변경되었습니다. 목록을 다시 조회해 주세요.</Alert>}
      {data&&!stale&& (data.candidateCount===0 ? <Alert>연결할 활성 명부가 없습니다.</Alert> : <fieldset disabled={busy||failed} className="grid gap-2">
        <legend className="text-sm font-semibold">대표 입주민 후보 ({data.candidateCount}명)</legend>
        {data.candidates.map(c=><label key={c.rosterEntryId} className="flex gap-3 rounded-xl border border-fixops-border p-3"><input type="radio" name={group} checked={selected===c.rosterEntryId} onChange={()=>{setSelected(c.rosterEntryId);setConfirmed(false);}}/><span>{c.name}<span className="block text-xs text-fixops-muted">{c.maskedContact}</span></span></label>)}
      </fieldset>)}
      {target.profile_source==="MANUAL"&&data?.candidateCount>0&&!stale&&<label className="flex gap-2 text-sm"><input type="checkbox" checked={confirmed} disabled={busy||failed} onChange={e=>setConfirmed(e.target.checked)}/> 기존 직접 등록 개인정보를 선택한 명부의 성명·연락처로 교체하는 데 동의합니다.</label>}
      {!failed&&<Button variant="secondary" disabled={busy||loading} onClick={()=>setRevision(v=>v+1)}>명부 다시 조회</Button>}
    </div>
  </Modal>;
}
