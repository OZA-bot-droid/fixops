import { useToast } from "../../components/ui/ToastProvider";
import { useOrganization } from "./OrganizationProvider";
import { allowsAdminOperation } from "./businessPermissionPolicy.mjs";
import { useEffect, useState, useRef } from "react";
import api, { unwrap } from "../../api/client";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import HouseholdRosterCandidateModal from "./HouseholdRosterCandidateModal";
import HouseholdProfileReadModal from "./HouseholdProfileReadModal";
import HouseholdProfileLinkModal from "./HouseholdProfileLinkModal";
import { canLinkProfile } from "./householdProfileLink.mjs";
import { householdId, reissueRequest } from "./householdRosterSelection.mjs";

export default function HouseholdAccountsPanel({ orgId, complexId }) {
  const scope=useOrganization();
  const has=code=>allowsAdminOperation(scope,code);
  const base = `/organizations/${orgId}/complexes/${complexId}/household-accounts`;
  const [rows,setRows]=useState([]);
  const [page,setPage]=useState(0);
  const [draft,setDraft]=useState("");
  const [query,setQuery]=useState("");
  const [status,setStatus]=useState("ALL");
  const [total,setTotal]=useState(0);
  const [summary,setSummary]=useState(null);
  const labels={VACANT:"공실",PENDING_ACTIVATION:"활성화 대기",ACTIVE:"입주 중"};
  const [revision,setRevision]=useState(0);
  const [loading,setLoading]=useState(true);
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState("");
  const [lookupError,setLookupError]=useState("");
  const [uncertain,setUncertain]=useState("");
  const {notify}=useToast();
  const [credential,setCredential]=useState(null);
  const [resetTarget,setResetTarget]=useState(null);
  const [rosterTarget,setRosterTarget]=useState(null);
  const [linkTarget,setLinkTarget]=useState(null);
  const [profileTarget,setProfileTarget]=useState(null);
  const lock=useRef(false);
  useEffect(()=>{
    const controller=new AbortController();
    setLoading(true);setRows([]);setLookupError("");setSummary(null);
    api.get(base+"/search",{params:{page,size:20,q:query,status},signal:controller.signal}).then(unwrap).then(v=>{
      if(!Array.isArray(v?.items)||!Number.isSafeInteger(v?.total)||v.total<0||!v.summary)throw new Error("INVALID_RESPONSE");
      if(!controller.signal.aborted){setRows(v.items);setTotal(v.total);setSummary(v.summary);setLoading(false);if(page>0&&page*20>=v.total)setPage(Math.max(0,Math.ceil(v.total/20)-1));}
    }).catch(e=>{if(!controller.signal.aborted){setLookupError(explainError(e));setLoading(false);}});
    return ()=>controller.abort();
  },[base,page,revision,query,status]);
  async function run(path,issue=false,body={}){
    const code=path==="/generate"?"HOUSEHOLD_GENERATE":path.endsWith("/activation-code")?"HOUSEHOLD_ISSUE":path.endsWith("/reset")?"HOUSEHOLD_RESET":path.endsWith("/profile/roster")?"HOUSEHOLD_PROFILE_WRITE":null;
    if(lock.current||uncertain||!code||!has(code))return false;
    lock.current=true;setBusy(true);setError("");setCredential(null);
    try{
      const v=unwrap(await api.post(base+path,body,path==="/generate"?{timeout:120000}:{}));
      if(issue){setCredential(v);setRosterTarget(null);}
      else if(path.endsWith("/profile/roster")) {notify("입주자 명부 연결 완료",{tone:"success"});setLinkTarget(null);}
      else if(path.endsWith("/reset")) {notify("세대 계정 초기화 완료",{tone:"success"});setResetTarget(null);}
      else notify(`신규 ${v.created}개 · 기존 ${v.skipped}개`,{tone:"success"});
      setRevision(x=>x+1);return true;
    }catch(e){
      if(["ECONNABORTED","ETIMEDOUT","ERR_NETWORK"].includes(e?.code)||[408,502,503,504].includes(e?.response?.status)){
        setUncertain(issue?"활성화 코드 발급 결과를 확인할 수 없습니다. 목록에서 상태를 확인하세요. 코드를 받지 못했다면 상태 확인 후 재발급해야 합니다.":"서버에서 요청을 처리했을 수 있습니다. 목록을 확인한 후에만 다시 요청하세요.");
        setRosterTarget(null);setLinkTarget(null);setResetTarget(null);setLoading(true);setRevision(x=>x+1);
      }else setError(explainError(e));
      return false;
    }
    finally{lock.current=false;setBusy(false);}
  }
  return <Card className="grid gap-4 p-6">
    <h2 className="font-bold">세대 계정 관리</h2>
    <p className="text-sm text-fixops-muted">선택 단지의 등록된 UNIT 기준으로 계정을 생성합니다. 입주자 명부 업로드는 필요하지 않습니다. 세대 로그인은 활성화 코드로 비밀번호를 설정한 후 이용할 수 있습니다. 공실 계정 발급 시 명부의 대표 입주민 정보를 연결할 수 있습니다. 명부 등록은 본인인증이 아닙니다.</p>
    {summary&&<div className="grid grid-cols-2 gap-3 lg:grid-cols-4">{[["발급된 전체 세대","total"],["입주 중","active"],["활성화 대기","pending"],["공실","vacant"]].map(([label,key])=><div key={key} className="rounded-lg border border-fixops-border p-4"><p className="text-xs text-fixops-muted">{label}</p><p className="mt-2 text-2xl font-bold">{summary[key]}</p></div>)}</div>}
    <form className="grid gap-3 sm:grid-cols-[1fr_180px_auto]" onSubmit={e=>{e.preventDefault();setCredential(null);setPage(0);setQuery(draft.trim());}}>
      <Field label="동·호수 또는 로그인 ID" value={draft} maxLength={100} onChange={e=>setDraft(e.target.value)} disabled={busy}/>
      <Field label="입주 상태" as="select" value={status} disabled={busy} onChange={e=>{setCredential(null);setPage(0);setStatus(e.target.value);}}><option value="ALL">전체</option>{Object.entries(labels).map(([key,label])=><option key={key} value={key}>{label}</option>)}</Field>
      <Button type="submit" variant="secondary" disabled={busy} className="self-end">검색</Button>
    </form>
    <Button disabled={busy||loading||!!uncertain||!has("HOUSEHOLD_GENERATE")} onClick={()=>run("/generate")}>세대 계정 일괄 생성</Button>
    {error&&<Alert tone="error">{error}</Alert>}
    {uncertain&&<div role="status" className="grid gap-2 rounded-md border border-fixops-border p-3"><p>{uncertain}</p><div className="flex flex-wrap gap-2"><Button variant="secondary" disabled={busy||loading} onClick={()=>setRevision(x=>x+1)}>목록 다시 조회</Button><Button variant="secondary" disabled={busy||loading||!!lookupError} onClick={()=>setUncertain("")}>목록 확인 완료</Button></div></div>}
    {lookupError&&<div className="grid gap-2"><Alert tone="error">목록 조회 실패: {lookupError}</Alert><Button variant="secondary" disabled={busy||loading} onClick={()=>setRevision(x=>x+1)}>목록 다시 조회</Button></div>}
    {has("HOUSEHOLD_ISSUE")&&credential&&<div className="grid gap-2 rounded-md border border-fixops-border p-4">
      <p className="font-semibold">입주민 전달용 정보 (발급 시에만 표시)</p>
      <Field label="로그인 ID" value={credential.loginId} readOnly />
      <Field label="활성화 코드" value={credential.activationCode} readOnly />
      <p className="text-xs text-fixops-muted">개인정보: {credential.profileSource === "ROSTER" ? "명부 기반 등록" : credential.profileSource === "MANUAL" ? "직접 등록" : "미등록"}</p>
      <p className="text-xs text-fixops-muted">24시간 유효 · 재발급하면 기존 코드는 무효화됩니다.</p>
      <Button variant="secondary" onClick={()=>setCredential(null)}>닫기</Button>
    </div>}
    {loading&&<p role="status">조회 중…</p>}
    {!loading&&!lookupError&&!rows.length&&<p>검색 조건에 해당하는 세대 계정이 없습니다.</p>}
    {rows.map(row=><div key={row.member_id} className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border py-3">
      <div><p className="font-semibold">{row.building_no} / {row.unit_no}</p><p className="text-xs text-fixops-muted">{row.login_id} · {labels[row.occupancy_status] || row.occupancy_status} · 개인정보: {({NONE:"미등록",MANUAL:"직접 등록",ROSTER:"명부 등록"})[row.profile_source] || "확인 필요"}</p></div>
      <div className="flex flex-wrap gap-2">{has("HOUSEHOLD_PROFILE_READ")&&row.occupancy_status!=="VACANT"&&["ROSTER","MANUAL"].includes(row.profile_source)&&<Button variant="secondary" disabled={busy||loading} onClick={()=>{setCredential(null);setProfileTarget(row);}}>개인정보 확인</Button>}{has("HOUSEHOLD_PROFILE_WRITE")&&has("ROSTER_READ")&&canLinkProfile(row)&&<Button variant="secondary" disabled={busy||loading||!!uncertain} onClick={()=>{setCredential(null);setError("");setLinkTarget(row);}}>명부 연결</Button>}<Button variant="secondary" disabled={busy||loading||!!uncertain||!has("HOUSEHOLD_ISSUE")||row.occupancy_status==="ACTIVE"} onClick={()=>{
        try {
          const id=householdId(row.member_id);
          if(row.occupancy_status==="VACANT"){setCredential(null);setError("");setRosterTarget(row);}
          else run(`/${id}/activation-code`,true,reissueRequest(row));
        }catch(e){setError("세대 정보가 변경되었습니다. 목록을 다시 조회해 주세요.");setRevision(x=>x+1);}
      }}>{row.occupancy_status==="PENDING_ACTIVATION"?"활성화 코드 재발급":"활성화 코드 발급"}</Button><Button variant="danger" disabled={busy||loading||!!uncertain||!has("HOUSEHOLD_RESET")||row.occupancy_status==="VACANT"} onClick={()=>{setCredential(null);setResetTarget(row)}}>계정 초기화</Button></div>
    </div>)}
    <div className="flex justify-between"><Button variant="secondary" disabled={busy||loading||page===0} onClick={()=>{setCredential(null);setPage(p=>p-1)}}>이전</Button><span>{page+1} / {Math.max(1,Math.ceil(total/20))} 페이지 · 검색 {total}건</span><Button variant="secondary" disabled={busy||loading||(page+1)*20>=total} onClick={()=>{setCredential(null);setPage(p=>p+1)}}>다음</Button></div>
    {has("HOUSEHOLD_ISSUE")&&rosterTarget&&<HouseholdRosterCandidateModal key={`${base}:${rosterTarget.member_id}`} base={base} target={rosterTarget} onClose={()=>{if(!lock.current){setRosterTarget(null);setRevision(x=>x+1);}}} busy={busy} issueError={error} onIssue={body=>run(`/${householdId(rosterTarget.member_id)}/activation-code`,true,body)}/> }
    {has("HOUSEHOLD_PROFILE_READ")&&profileTarget&&<HouseholdProfileReadModal key={`${base}:${profileTarget.member_id}`} base={base} target={profileTarget} onClose={()=>setProfileTarget(null)}/>}
    {has("HOUSEHOLD_PROFILE_WRITE")&&has("ROSTER_READ")&&linkTarget&&<HouseholdProfileLinkModal key={`${base}:${linkTarget.member_id}`} base={base} target={linkTarget} busy={busy} issueError={error} onClose={()=>{if(!lock.current){setLinkTarget(null);setRevision(x=>x+1);}}} onLink={body=>run(`/${householdId(linkTarget.member_id)}/profile/roster`,false,body)}/>}
    <Modal open={!!resetTarget&&has("HOUSEHOLD_RESET")} title="세대 계정 초기화" description={`${resetTarget?.building_no ?? ""} / ${resetTarget?.unit_no ?? ""}`} onClose={()=>{if(!busy)setResetTarget(null)}} footer={<><Button variant="secondary" disabled={busy} onClick={()=>setResetTarget(null)}>취소</Button><Button variant="danger" disabled={busy||!resetTarget} onClick={()=>run(`/${resetTarget.member_id}/reset`)}>초기화 확인</Button></>}><p>기존 비밀번호와 활성화 코드를 폐기하고 모든 로그인 세션을 종료합니다. 입주 이력은 보존됩니다. 입주자 명부는 자동 수정되지 않습니다.</p>{error&&<Alert tone="error">{error}</Alert>}</Modal>
  </Card>;
}
