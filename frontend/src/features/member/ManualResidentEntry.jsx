import { useToast } from "../../components/ui/ToastProvider";
import MutationOutcomeNotice, { useMutationOutcome } from "./MutationOutcomeNotice";
import { mutationOutcomeUnknown } from "./mutationOutcome.mjs";
import { validateResidentInput } from "./residentInput.mjs";
import { useEffect, useId, useRef, useState } from "react";
import { Alert, Button, Card, CustomSelect, Field, Modal } from "../../components/ui";
import LinkButton from "../../components/ui/LinkButton";
import { explainError, errorCode } from "../../api/errors";
import api, { unwrap } from "../../api/client";
import { listLocations } from "../asset/locationApi";
import { residentLocationOptions } from "./residentLocationOptions.mjs";

const empty = { name: "", contact: "" };
export default function ManualResidentEntry({ organizationId, complexId }) {
  const { notify } = useToast();
  const [open,setOpen]=useState(false), [busy,setBusy]=useState(false);
  const [data,setData]=useState(empty), [error,setError]=useState(""), [saved,setSaved]=useState(false);
  const [catalog,setCatalog]=useState(null), [loading,setLoading]=useState(false), [loadError,setLoadError]=useState("");
  const [buildingId,setBuildingId]=useState(""), [unitId,setUnitId]=useState(""), [revision,setRevision]=useState(0);
  const pending=useRef(false), mounted=useRef(false);
  const outcome=useMutationOutcome();
  const buildingLabel=useId(), unitLabel=useId();
  useEffect(()=>{mounted.current=true;return ()=>{mounted.current=false;};},[]);
  useEffect(()=>{
    if (!open) return;
    const controller=new AbortController();
    setCatalog(null);setLoading(true);setLoadError("");setBuildingId("");setUnitId("");
    listLocations(organizationId,complexId,controller.signal).then(rows=>{
      if(controller.signal.aborted)return;
      const result=residentLocationOptions(rows,organizationId,complexId);
      setCatalog(result);
      if(result.buildings.length===1)setBuildingId(result.buildings[0].value);
    }).catch(e=>{if(!controller.signal.aborted)setLoadError(explainError(e)||"동·호수 조회에 실패했습니다.");})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false);});
    return ()=>controller.abort();
  },[open,organizationId,complexId,revision]);
  const building=catalog?.buildings.find(b=>b.value===buildingId);
  const unit=building?.units.find(u=>u.value===unitId);
  const input=validateResidentInput(data.name,data.contact);
  const canSubmit=!!building&&!!unit&&!loading&&!loadError&&!busy&&!outcome.blocked&&input.valid;
  function close(){if(!pending.current){setOpen(false);setData(empty);setError("");setCatalog(null);setBuildingId("");setUnitId("");}}
  function refresh(){if(pending.current)return;setCatalog(null);setBuildingId("");setUnitId("");setLoadError("");setLoading(true);setRevision(v=>v+1);}
  async function submit(e){
    e.preventDefault();if(pending.current||outcome.isBlocked()||!canSubmit)return;
    pending.current=true;setBusy(true);setError("");
    try {
      const result=unwrap(await api.post(`/complexes/${complexId}/roster-entries`,{buildingNo:building.code,unitNo:unit.code,name:input.name,contact:input.contact}));
      if(result?.id==null)throw new Error("INVALID_RESPONSE");
      if(mounted.current){setSaved(true); notify("입주민 정보가 등록되었습니다.", { tone: "success", announce: false });setOpen(false);setData(empty);setCatalog(null);setBuildingId("");setUnitId("");}
    }catch(e){if(mounted.current){if(mutationOutcomeUnknown(e)){outcome.markUnknown();setError("");return;}const code=errorCode(e);setError(code==="ROSTER_IMPORT_CONFLICT"?"이미 등록된 정보이거나 명부 상태가 변경되었습니다. 기존 정보를 확인해 주세요.":code==="ROSTER_VALIDATION_FAILED"?"입력값 또는 선택한 세대 정보를 확인해 주세요. 동·호수 목록을 다시 조회합니다.":explainError(e));if(code==="ROSTER_VALIDATION_FAILED"){setCatalog(null);setBuildingId("");setUnitId("");setRevision(v=>v+1);}}}
    finally{pending.current=false;if(mounted.current)setBusy(false);}
  }
  return <Card className="mb-6 grid gap-3 p-6">
    <div className="flex flex-wrap items-center justify-between gap-3"><h2 className="font-bold">입주민 직접 등록</h2><Button onClick={()=>{setSaved(false);setOpen(true);}}>입주민 추가</Button></div>
    <p className="text-sm text-fixops-muted">등록된 동·호수를 선택하여 명부 파일 없이 입주민 정보를 추가합니다. 등록 후 본인 확인 및 세대 연결이 필요합니다.</p>
    {!open&&<MutationOutcomeNotice outcome={outcome} busy={busy} check="개별 입주민 관리 또는 등록코드 발급 목록에서 기존 명부를 확인해 주세요."/>}
    {saved&&<><Alert tone="success">입주민 정보가 등록되었습니다.</Alert><LinkButton to="/residents/registration-codes">등록코드 발급 관리</LinkButton></>}
    <Modal open={open} title="입주민 직접 등록" onClose={close}>
      <MutationOutcomeNotice outcome={outcome} busy={busy} check="개별 입주민 관리 또는 등록코드 발급 목록에서 기존 명부를 확인해 주세요."/>
      <form className="grid gap-4" onSubmit={submit}>
        <div className="flex items-center justify-between gap-2"><p className="text-sm font-semibold">세대 선택</p><Button variant="secondary" size="sm" disabled={busy||loading} onClick={refresh}>동·호수 다시 조회</Button></div>
        {loading&&<p role="status" className="text-sm text-fixops-muted">등록된 동·호수 조회 중…</p>}
        {loadError&&<Alert tone="error">{loadError}</Alert>}
        {catalog?.ambiguous>0&&<Alert>동·호수 코드가 중복되어 식별할 수 없는 세대 {catalog.ambiguous}개는 제외했습니다. 설비 관리에서 확인해 주세요.</Alert>}
        {catalog&&!catalog.buildings.length&&<Alert>등록 가능한 활성 세대가 없습니다. 설비 관리에서 동·호수를 먼저 등록해 주세요.</Alert>}
        <div className="grid gap-3 sm:grid-cols-2">
          <div className="grid min-w-0 gap-2"><span id={buildingLabel} className="text-[13px] font-semibold">동 (필수)</span><CustomSelect label="동" aria-labelledby={buildingLabel} searchable required options={catalog?.buildings||[]} value={buildingId} placeholder="동 선택" disabled={busy||loading||!catalog?.buildings.length} onValueChange={v=>{setBuildingId(v);setUnitId("");setError("");}} /></div>
          <div className="grid min-w-0 gap-2"><span id={unitLabel} className="text-[13px] font-semibold">호수 (필수)</span><CustomSelect label="호수" aria-labelledby={unitLabel} searchable required options={building?.units||[]} value={unitId} placeholder={building?"호수 선택":"동을 먼저 선택"} disabled={busy||loading||!building} onValueChange={v=>{setUnitId(v);setError("");}} /></div>
        </div>
        <Field label="성명 (필수)" autoComplete="off" error={data.name.length?input.nameError:undefined} required maxLength={100} disabled={busy} value={data.name} onChange={e=>setData(old=>({...old,name:e.target.value}))}/>
        <Field label="휴대전화 번호 (필수)" type="tel" inputMode="tel" autoComplete="off" hint="예: 010-1234-5678 또는 +82 10 1234 5678" error={data.contact.length?input.contactError:undefined} required maxLength={30} disabled={busy} value={data.contact} onChange={e=>setData(old=>({...old,contact:e.target.value}))}/>
        <Alert>기존 입주민 정보는 덮어쓰지 않습니다. 세대 연결은 본인 확인 후 진행합니다.</Alert>
        {error&&<Alert tone="error">{error}</Alert>}
        <div className="flex justify-end gap-2"><Button variant="secondary" disabled={busy} onClick={close}>취소</Button><Button type="submit" disabled={!canSubmit}>{busy?"등록 중…":"등록"}</Button></div>
      </form>
    </Modal>
  </Card>;
}
