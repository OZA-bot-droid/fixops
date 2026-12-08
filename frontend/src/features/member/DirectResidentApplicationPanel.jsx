import { useToast } from "../../components/ui/ToastProvider";
import ReadRetryNotice from "./ReadRetryNotice";
import MutationOutcomeNotice, { useMutationOutcome } from "./MutationOutcomeNotice";
import { mutationOutcomeUnknown } from "./mutationOutcome.mjs";
import { useEffect, useRef, useState } from "react";
import { useAuth } from "./AuthProvider";
import { getGeneration } from "../../api/authSession";
import ListPager from "../../components/ui/ListPager";
import { recoverEmptyPage } from "../../components/ui/pagination.mjs";
import api, { unwrap } from "../../api/client";
import { explainError, errorCode } from "../../api/errors";
import { Alert, Button, Card, CustomSelect, Field, Modal, StatusBadge } from "../../components/ui";
import { groupDirectUnits, directApplicationPayload } from "./directResidentOptions.mjs";

const base = "/resident-enrollments/direct", SIZE=20;
const label=(code,suffix)=>code.endsWith(suffix)?code:code+suffix;
const array = response => { const data=unwrap(response); if(!Array.isArray(data))throw new Error("INVALID_RESPONSE");return data; };

export default function DirectResidentApplicationPanel(){
  const { user }=useAuth();
  if(user?.emailVerified!==true)return <Card className="p-6"><h2 className="font-bold">명부 없이 직접 신청</h2><p className="mt-3 text-sm text-fixops-muted">이메일 인증을 완료한 후 직접 신청할 수 있습니다.</p></Card>;
  return <DirectForm key={user.id}/>;
}
function DirectForm(){
  const { notify } = useToast();
  const [query,setQuery]=useState("");
  const [search,setSearch]=useState(null);
  const [rawResult,setResult]=useState({items:[],loading:false,error:""});
  const currentResult=rawResult.request===search;
  const result=currentResult?rawResult:{items:[],loading:!!search,error:""};
  const [complex,setComplex]=useState(null);
  const [revision,setRevision]=useState(0);
  const [directory,setDirectory]=useState({groups:[],loading:false,error:"",scope:null,revision:null});
  const [building,setBuilding]=useState("");
  const [unit,setUnit]=useState("");
  const [confirm,setConfirm]=useState(false);
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState("");
  const [notice,setNotice]=useState("");
  const [historyPage,setHistoryPage]=useState(0);
  const [historyRevision,setHistoryRevision]=useState(0);
  const [rawHistory,setHistory]=useState({items:[],loading:true,error:""});
  const history=rawHistory.page===historyPage&&rawHistory.revision===historyRevision?rawHistory:{items:[],loading:true,error:""};
  const pending=useRef(false),mounted=useRef(false);
  const outcome=useMutationOutcome();
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  useEffect(()=>{
    if(!search)return;
    const controller=new AbortController();
    setResult({request:search,items:[],loading:true,error:""});
    api.get(base+"/complexes",{params:{q:search.q,page:search.page,size:SIZE},signal:controller.signal})
      .then(r=>{const items=array(r);if(!controller.signal.aborted){const back=recoverEmptyPage(search.page,items,search.recovered?0:1);if(back!==null){setSearch(s=>s===search?{...s,page:back,recovered:true}:s);return;}setResult({request:search,items,loading:false,error:""});}})
      .catch(e=>{if(!controller.signal.aborted)setResult({request:search,items:[],loading:false,error:explainError(e)});});
    return()=>controller.abort();
  },[search]);
  useEffect(()=>{
    const controller=new AbortController();
    setBuilding("");setUnit("");setConfirm(false);
    setDirectory({groups:[],loading:!!complex,error:"",scope:null,revision:null});
    if(!complex)return()=>controller.abort();
    const id=complex.id;
    api.get(base+"/units",{params:{complexId:id},signal:controller.signal})
      .then(r=>{const groups=groupDirectUnits(array(r));if(controller.signal.aborted)return;setDirectory({groups,loading:false,error:"",scope:id,revision});if(groups.length===1)setBuilding(groups[0].code);})
      .catch(e=>{if(!controller.signal.aborted)setDirectory({groups:[],loading:false,error:explainError(e),scope:null,revision:null});});
    return()=>controller.abort();
  },[complex,revision]);
  useEffect(()=>{
    const controller=new AbortController();setHistory({page:historyPage,revision:historyRevision,items:[],loading:true,error:""});
    api.get(base+"/mine",{params:{page:historyPage,size:SIZE},signal:controller.signal})
      .then(r=>{const items=array(r);if(!controller.signal.aborted)setHistory({page:historyPage,revision:historyRevision,items,loading:false,error:""});})
      .catch(e=>{if(!controller.signal.aborted)setHistory({page:historyPage,revision:historyRevision,items:[],loading:false,error:explainError(e)});});
    return()=>controller.abort();
  },[historyPage,historyRevision]);
  const ready=complex&&directory.scope===complex.id&&directory.revision===revision&&!directory.loading&&!directory.error;
  const groups=ready?directory.groups:[];
  const payload=ready?directApplicationPayload(complex.id,groups,building,unit):null;
  const reloadHistory=()=>{setHistoryPage(0);setHistoryRevision(v=>v+1);};
  const choose=item=>{if(pending.current)return;setComplex(item);setBuilding("");setUnit("");setDirectory({groups:[],loading:true,error:"",scope:null,revision:null});setRevision(v=>v+1);setError("");setNotice("");};
  const reloadUnits=()=>{setBuilding("");setUnit("");setRevision(v=>v+1);};
  async function submit(){
    if(!payload||pending.current||outcome.isBlocked())return;
    const generation=getGeneration();pending.current=true;setBusy(true);setError("");setNotice("");
    try{
      const data=unwrap(await api.post(base,payload));
      if(getGeneration()!==generation||!mounted.current)return;
      if(!data?.id||data.status!=="PENDING_REVIEW")throw new Error("INVALID_RESPONSE");
      setNotice("신청이 접수되었습니다. 관리사무소의 실제 거주 확인 및 심사를 기다려 주세요."); notify("입주민 직접 신청이 접수되었습니다.", { tone: "success", announce: false });setConfirm(false);setComplex(null);setBuilding("");setUnit("");reloadHistory();
    }catch(e){
      if(getGeneration()!==generation||!mounted.current)return;
      setConfirm(false);reloadHistory();
      if(mutationOutcomeUnknown(e)){outcome.markUnknown();setError("");return;}
      if(errorCode(e)==="INVALID_STATE_TRANSITION"){
        setError("기존 신청 또는 세대 접근 권한이 있거나 세대 정보가 변경되었습니다. 신청 내역과 세대 정보를 확인해 주세요.");reloadUnits();
      } else setError(explainError(e)+" 신청 결과가 불명확하면 내 신청 내역을 먼저 확인해 주세요.");
    }finally{pending.current=false;if(mounted.current)setBusy(false);}
  }
  return <Card className="grid gap-4 p-6">
    <h2 className="font-bold">명부 없이 직접 신청</h2>
    <Alert>등록 코드나 명부가 없는 경우 이용합니다. 이메일 인증은 신청 자격일 뿐이며, 관리사무소에서 거주 사실을 확인하고 승인하기 전에는 세대 이용 권한이 없습니다.</Alert>
    <form className="fixops-search-row flex flex-wrap items-end gap-3" onSubmit={e=>{e.preventDefault();if(!pending.current&&query.trim().length>=2){setConfirm(false);setComplex(null);setBuilding("");setUnit("");setError("");setNotice("");setSearch({q:query.trim(),page:0});}}}>
      <div className="min-w-0 flex-1"><Field label="단지명 또는 주소 (2자 이상)" value={query} maxLength={200} disabled={busy} onChange={e=>setQuery(e.target.value)}/></div>
      <Button type="submit" disabled={busy||query.trim().length<2}>검색</Button>
      <Button type="button" variant="secondary" disabled={busy} onClick={()=>{if(pending.current)return;setQuery("");setSearch(null);setResult({items:[],loading:false,error:"",request:null});setConfirm(false);setComplex(null);setBuilding("");setUnit("");setError("");setNotice("");}}>초기화</Button>
    </form>
    {search&&<p className="break-words text-xs text-fixops-muted">적용된 검색어: {search.q}</p>}
    {result.loading&&<p role="status">단지 조회 중…</p>}
    {result.error&&<><Alert tone="error">{result.error}</Alert><Button variant="secondary" disabled={busy} onClick={()=>setSearch(s=>s?{...s,recovered:false}:s)}>다시 조회</Button></>}
    {search&&!result.loading&&!result.error&&!result.items.length&&<p className="text-sm">{search.page>0?"현재 페이지에 단지가 없습니다. 처음 또는 이전 페이지를 이용해 주세요.":"신청 가능한 단지가 없습니다."}</p>}
    {result.items.map(item=><div key={item.id} className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border py-3"><div><p className="font-semibold">{item.display_name}</p><p className="text-sm text-fixops-muted">{item.road_address}</p></div><Button variant="secondary" disabled={busy||result.loading} onClick={()=>choose(item)}>{complex?.id===item.id?"선택됨":"선택"}</Button></div>)}
    {search&&<ListPager label="단지 검색 페이지" page={search.page} size={SIZE} count={result.items.length} maxPage={500} loading={result.loading} error={!!result.error} busy={busy} onPage={page=>setSearch(s=>({...s,page,recovered:false}))}/>}
    {complex&&<div className="grid gap-3 border-t border-fixops-border pt-4">
      <div className="flex flex-wrap justify-between items-center gap-2"><p className="font-semibold">{complex.display_name}</p><Button variant="secondary" disabled={busy||directory.loading} onClick={reloadUnits}>세대 다시 조회</Button></div>
      {directory.loading&&<p role="status">동·호수 조회 중…</p>}
      <ReadRetryNotice error={directory.error} busy={busy||directory.loading} onRetry={reloadUnits}/>
      {ready&&!groups.length&&<Alert>신청 가능한 세대 정보가 없습니다. 관리사무소에 문의해 주세요.</Alert>}
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="grid gap-2"><span className="text-sm font-semibold">동</span><CustomSelect label="동" searchable required value={building} placeholder="동 선택" disabled={busy||!ready||groups.length<=1} options={groups.map(b=>({value:b.code,label:label(b.code,"동")}))} onValueChange={v=>{setBuilding(v);setUnit("");}}/></div>
        <div className="grid gap-2"><span className="text-sm font-semibold">호수</span><CustomSelect label="호수" searchable required value={unit} placeholder={building?"호수 선택":"동을 먼저 선택"} disabled={busy||!ready||!building} options={(groups.find(b=>b.code===building)?.units||[]).map(u=>({value:String(u.locationId),label:label(u.unitNo,"호")}))} onValueChange={setUnit}/></div>
      </div>
      <Button disabled={!payload||busy||outcome.blocked} onClick={()=>{if(!outcome.isBlocked()&&!pending.current)setConfirm(true);}}>관리자 심사 신청</Button>
    </div>}
    <MutationOutcomeNotice outcome={outcome} busy={busy||history.loading} lookupError={!!history.error} check="아래 내 직접 신청 내역에서 접수 여부를 확인해 주세요."/>
    {error&&<Alert tone="error">{error}</Alert>}{notice&&<Alert tone="success">{notice}</Alert>}
    <Modal open={confirm&&!!payload} title="입주민 직접 신청" onClose={()=>{if(!pending.current)setConfirm(false);}} footer={<><Button variant="secondary" disabled={busy} onClick={()=>setConfirm(false)}>취소</Button><Button disabled={busy||outcome.blocked||!payload} onClick={submit}>{busy?"접수 중…":"신청"}</Button></>}>
      <p className="text-sm">{complex?.display_name} · {label(building,"동")} {payload&&label(payload.unitNo,"호")}</p><p className="mt-3 text-sm">실제 거주 확인이 필요하며 승인 전에는 세대 권한을 사용할 수 없습니다.</p>
    </Modal>
    <div className="grid gap-3 border-t border-fixops-border pt-4">
      <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-bold">내 직접 신청 내역</h3><Button variant="secondary" disabled={busy||history.loading} onClick={()=>setHistoryRevision(v=>v+1)}>새로고침</Button></div>
      {history.loading&&<p role="status">조회 중…</p>}<ReadRetryNotice error={history.error} busy={busy||history.loading} onRetry={()=>setHistoryRevision(v=>v+1)}/>
      {!history.loading&&!history.error&&!history.items.length&&<p className="text-sm text-fixops-muted">{historyPage>0?"현재 페이지에 신청 내역이 없습니다.":"신청 내역이 없습니다."}</p>}
      {history.items.map(item=><div key={item.id} className="flex flex-wrap justify-between gap-3 border-t border-fixops-border py-3"><div><p className="font-semibold">{item.display_name} · {label(item.building_no,"동")} {label(item.unit_no,"호")}</p><p className="text-xs text-fixops-muted">신청 #{item.id} · 관리자 직접 심사</p></div><StatusBadge status={item.status}/></div>)}
      <ListPager label="신청 내역 페이지" page={historyPage} size={SIZE} count={history.items.length} maxPage={500} loading={history.loading} error={!!history.error} busy={busy} onPage={setHistoryPage}/>
    </div>
  </Card>;
}
