import { useToast } from "../../components/ui/ToastProvider";
import ReadRetryNotice from "./ReadRetryNotice";
import MutationOutcomeNotice, { useMutationOutcome } from "./MutationOutcomeNotice";
import { mutationOutcomeUnknown } from "./mutationOutcome.mjs";
import { validateResidentInput } from "./residentInput.mjs";
import ResidentExitPanel from "./ResidentExitPanel";
import { useEffect, useRef, useState } from "react";
import api, { unwrap } from "../../api/client";
import { explainError, errorCode } from "../../api/errors";
import { Alert, Button, Card, Field, Modal, StatusBadge } from "../../components/ui";
const base = "/resident-enrollments/direct/review";
const SIZE = 20;
function DirectResidentReviewPanel({ organizationId, complexId }) {
  const { notify } = useToast();
  const [page,setPage] = useState(0), [revision,setRevision] = useState(0);
  const [result,setResult] = useState({items:[],loading:true,error:""});
  const [selected,setSelected] = useState(null), [name,setName] = useState(""), [contact,setContact] = useState("");
  const [confirmed,setConfirmed] = useState(false), [busy,setBusy] = useState(false);
  const [notice,setNotice] = useState(""), [error,setError] = useState("");
  const pending = useRef(false), mounted = useRef(false);
  const outcome=useMutationOutcome();
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  useEffect(()=>{
    const controller = new AbortController();
    setResult({items:[],loading:true,error:""});
    api.get(base,{params:{organizationId,complexId,page,size:SIZE},signal:controller.signal})
      .then(unwrap).then(items=>{if(!Array.isArray(items))throw new Error("INVALID_RESPONSE");if(!controller.signal.aborted)setResult({items,loading:false,error:""});})
      .catch(e=>{if(!controller.signal.aborted)setResult({items:[],loading:false,error:explainError(e)});});
    return ()=>controller.abort();
  },[organizationId,complexId,page,revision]);
  function open(item,approve){if(pending.current||outcome.isBlocked())return;setSelected({item,approve});setName("");setContact("");setConfirmed(false);setError("");setNotice("");}
  function close(){if(pending.current)return;setSelected(null);setName("");setContact("");setConfirmed(false);setError("");}
  const input=validateResidentInput(name,contact);
  const valid=!!selected&&(!selected.approve||(confirmed&&input.valid));
  async function decide(){
    if(!valid||pending.current||outcome.isBlocked())return;
    pending.current=true;setBusy(true);setError("");
    try {
      const data=unwrap(await api.patch(`${base}/${selected.item.id}`,{organizationId,complexId,approve:selected.approve,residenceConfirmed:selected.approve&&confirmed,...(selected.approve?{name:input.name,contact:input.contact}:{})}));
      if(data?.status!==(selected.approve?"APPROVED":"REJECTED"))throw new Error("INVALID_RESPONSE");
      if(!mounted.current)return;
      setNotice(selected.approve?"승인되었습니다. 신청자는 다시 로그인해야 합니다.":"반려되었습니다."); notify(selected.approve ? "직접 신청이 승인되었습니다." : "직접 신청이 반려되었습니다.", { tone: "success", announce: false });
      setSelected(null);setName("");setContact("");setConfirmed(false);setPage(0);setRevision(v=>v+1);
    }catch(e){if(mounted.current&&mutationOutcomeUnknown(e)){outcome.markUnknown();setSelected(null);setName("");setContact("");setConfirmed(false);setPage(0);setRevision(v=>v+1);return;}if(mounted.current)setError(errorCode(e)==="INVALID_STATE_TRANSITION"?"세대, 기존 명부 또는 권한 상태가 변경되었거나 중복되었습니다. 확인 후 다시 시도해 주세요.":explainError(e));}
    finally{pending.current=false;if(mounted.current)setBusy(false);}
  }
  return <Card className="grid gap-4 p-6">
    <div className="flex flex-wrap items-center justify-between gap-3"><h2 className="font-bold">명부 없는 직접 신청 심사</h2><Button variant="secondary" disabled={busy||result.loading} onClick={()=>setRevision(v=>v+1)}>새로고침</Button></div>
    <Alert>이메일 인증은 거주 증명이 아닙니다. 관리사무소에서 신청자 본인 및 실제 거주 사실을 확인한 경우에만 승인하세요.</Alert>
    <MutationOutcomeNotice outcome={outcome} busy={busy||result.loading} lookupError={!!result.error} check="갱신된 심사 목록과 입주민 명부에서 승인 또는 반려 결과를 확인해 주세요."/>
    {notice&&<Alert tone="success">{notice}</Alert>}
    {result.loading&&<p role="status">조회 중…</p>}<ReadRetryNotice error={result.error} busy={busy||result.loading} onRetry={()=>setRevision(v=>v+1)}/>
    {!result.loading&&!result.error&&!result.items.length&&<p>직접 신청 심사 대기 내역이 없습니다.</p>}
    {result.items.map(item=><div key={item.id} className="grid gap-3 border-t border-fixops-border py-4"><div className="flex flex-wrap justify-between gap-2"><p className="font-semibold">{item.building_no} / {item.unit_no}</p><StatusBadge status={item.status}/></div><p className="text-sm">{item.display_name} · 회원 #{item.member_id} · 신청 #{item.id}</p><div className="flex gap-2"><Button disabled={busy||outcome.blocked} onClick={()=>open(item,true)}>승인</Button><Button variant="secondary" disabled={busy||outcome.blocked} onClick={()=>open(item,false)}>반려</Button></div></div>)}
    <div className="flex justify-between items-center"><Button variant="secondary" disabled={busy||result.loading||page===0} onClick={()=>setPage(p=>p-1)}>이전</Button><span>{page+1} 페이지</span><Button variant="secondary" disabled={busy||result.loading||result.items.length<SIZE} onClick={()=>setPage(p=>p+1)}>다음</Button></div>
    <Modal open={!!selected} title={selected?.approve?"직접 신청 승인":"직접 신청 반려"} onClose={close} footer={<><Button variant="secondary" disabled={busy} onClick={close}>취소</Button><Button variant={selected?.approve?"primary":"danger"} disabled={busy||outcome.blocked||!valid} onClick={decide}>{busy?"처리 중…":"결정 확인"}</Button></>}>
      {selected&&<div className="grid gap-3"><p>{selected.item.display_name} · {selected.item.building_no} / {selected.item.unit_no}</p>{selected.approve?<><Alert>확인된 실제 성명과 연락처를 사용합니다. 기존 명부와 일치하면 서버의 재사용 조건을 확인하며, 충돌이 있는 경우 승인이 차단됩니다.</Alert><Field label="확인된 성명 (필수)" required autoComplete="off" error={name.length?input.nameError:undefined} value={name} maxLength={100} disabled={busy} onChange={e=>setName(e.target.value)}/><Field label="확인된 연락처 (필수)" type="tel" required inputMode="tel" autoComplete="off" hint="예: 010-1234-5678 또는 +82 10 1234 5678" error={contact.length?input.contactError:undefined} value={contact} maxLength={30} disabled={busy} onChange={e=>setContact(e.target.value)}/><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={confirmed} disabled={busy} onChange={e=>setConfirmed(e.target.checked)}/>신청자 본인 및 해당 세대 실제 거주 사실을 확인했습니다.</label></>:<Alert>신청만 반려하며 기존 명부와 접근 권한은 변경하지 않습니다.</Alert>}{error&&<Alert tone="error">{error}</Alert>}</div>}
    </Modal>
  </Card>;
}

export default function DirectResidentReviewAndExit({ organizationId, complexId }) {
  const scopeKey = `${organizationId}:${complexId}`;
  return <div className="grid gap-5">
    <DirectResidentReviewPanel key={`review:${scopeKey}`} organizationId={organizationId} complexId={complexId} />
    <ResidentExitPanel key={`exit:${scopeKey}`} organizationId={organizationId} complexId={complexId} />
  </div>;
}
