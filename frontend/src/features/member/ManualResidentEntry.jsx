import { useRef, useState } from "react";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
import LinkButton from "../../components/ui/LinkButton";
import { explainError, errorCode } from "../../api/errors";
import api, { unwrap } from "../../api/client";

const empty = { buildingNo: "", unitNo: "", name: "", contact: "" };
export default function ManualResidentEntry({ complexId }) {
  const [open,setOpen]=useState(false), [busy,setBusy]=useState(false);
  const [data,setData]=useState(empty), [error,setError]=useState(""), [saved,setSaved]=useState(false);
  const pending=useRef(false);
  function close(){ if(!pending.current){setOpen(false);setData(empty);setError("");} }
  async function submit(e){
    e.preventDefault(); if(pending.current)return;
    pending.current=true;setBusy(true);setError("");
    try {
      const result=unwrap(await api.post(`/complexes/${complexId}/roster-entries`,Object.fromEntries(Object.entries(data).map(([k,v])=>[k,v.trim()]))));
      if(result?.id==null)throw new Error("INVALID_RESPONSE");
      setSaved(true);setOpen(false);setData(empty);
    } catch(e){setError(errorCode(e)==="ROSTER_IMPORT_CONFLICT"?"이미 등록된 정보이거나 명부 상태가 변경되었습니다. 등록코드 관리에서 기존 정보를 확인해 주세요.":explainError(e));}
    finally{pending.current=false;setBusy(false);}
  }
  return <Card className="mb-6 grid gap-3 p-6">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h2 className="font-bold">입주민 직접 등록</h2>
      <Button onClick={()=>{setSaved(false);setOpen(true);}}>입주민 추가</Button>
    </div>
    <p className="text-sm text-fixops-muted">명부 파일 없이 입주민 정보를 추가합니다. 등록 후 본인 확인 및 세대 연결이 필요합니다.</p>
    {saved&&<><Alert tone="success">입주민 정보가 등록되었습니다.</Alert><LinkButton to="/residents/registration-codes">등록코드 발급 관리</LinkButton></>}
    <Modal open={open} title="입주민 직접 등록" onClose={close}>
      <form className="grid gap-4" onSubmit={submit}>
        {[["buildingNo","동",40],["unitNo","호수",40],["name","이름",100],["contact","휴대전화 번호",30]].map(([key,label,maxLength])=><Field key={key} label={label} type={key==="contact"?"tel":"text"} required maxLength={maxLength} disabled={busy} value={data[key]} onChange={e=>setData(old=>({...old,[key]:e.target.value}))}/>)}
        <Alert>Asset에 등록된 실제 동·호수를 입력하세요. 기존 입주민 정보는 덮어쓰지 않습니다.</Alert>
        {error&&<Alert tone="error">{error}</Alert>}
        <div className="flex justify-end gap-2"><Button variant="secondary" disabled={busy} onClick={close}>취소</Button><Button type="submit" disabled={busy}>{busy?"등록 중…":"등록"}</Button></div>
      </form>
    </Modal>
  </Card>;
}
