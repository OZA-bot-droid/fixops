import { useToast } from "../../components/ui/ToastProvider";
import ReadRetryNotice from "./ReadRetryNotice";
import MutationOutcomeNotice, { useMutationOutcome } from "./MutationOutcomeNotice";
import { mutationOutcomeUnknown } from "./mutationOutcome.mjs";
import { useEffect, useRef, useState } from "react";
import ListPager from "../../components/ui/ListPager";
import { recoverEmptyPage } from "../../components/ui/pagination.mjs";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
const base="/resident-enrollments/management", SIZE=20;
export default function ResidentExitPanel({organizationId,complexId}){
  const { notify } = useToast();
  const [query,setQuery]=useState(""),[search,setSearch]=useState({q:"",page:0,revision:0});
  const [rawResult,setResult]=useState({items:[],loading:true,error:""});
  const currentResult=rawResult.request===search&&rawResult.organizationId===organizationId&&rawResult.complexId===complexId;
  const result=currentResult?rawResult:{items:[],loading:true,error:""};
  const [selected,setSelected]=useState(null),[confirmed,setConfirmed]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState(""),[notice,setNotice]=useState("");
  const pending=useRef(false),mounted=useRef(false);
  const outcome=useMutationOutcome();
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  useEffect(()=>{const c=new AbortController();setResult({request:search,organizationId,complexId,items:[],loading:true,error:""});api.get(base,{params:{organizationId,complexId,q:search.q,page:search.page,size:SIZE},signal:c.signal}).then(unwrap).then(items=>{if(!Array.isArray(items))throw new Error("INVALID_RESPONSE");if(!c.signal.aborted){const back=recoverEmptyPage(search.page,items,search.recovered?0:1);if(back!==null){setSearch(s=>s===search?{...s,page:back,recovered:true}:s);return;}setResult({request:search,organizationId,complexId,items,loading:false,error:""});}}).catch(e=>{if(!c.signal.aborted)setResult({request:search,organizationId,complexId,items:[],loading:false,error:explainError(e)});});return()=>c.abort();},[organizationId,complexId,search]);
  function open(item,action){if(pending.current||outcome.isBlocked()||result.loading)return;setSelected({item,action});setConfirmed(false);setError("");setNotice("");}
  function close(){if(!pending.current){setSelected(null);setConfirmed(false);setError("");}}
  function refresh(){setSearch(s=>({...s,revision:s.revision+1,recovered:false}));}
  async function decide(){if(!selected||!confirmed||pending.current||outcome.isBlocked())return;pending.current=true;setBusy(true);setError("");try{const data=unwrap(await api.patch(`${base}/${selected.item.id}`,{organizationId,complexId,expectedConnectionId:selected.item.connection_id??null,action:selected.action,confirmed:true}));if(data?.linked!==false||data.status!==(selected.action==="MOVE_OUT"?"MOVED_OUT":"ACTIVE"))throw new Error("INVALID_RESPONSE");if(mounted.current){setSelected(null);setConfirmed(false);setNotice("처리했습니다. 연결된 회원은 다시 로그인해야 합니다."); notify("입주민 관리 작업이 완료되었습니다.", { tone: "success", announce: false });refresh();}}catch(e){if(mounted.current){if(mutationOutcomeUnknown(e)){outcome.markUnknown();setSelected(null);setConfirmed(false);refresh();}else setError(explainError(e));}}finally{pending.current=false;if(mounted.current)setBusy(false);}}
  return <Card className="grid gap-4 p-6">
    <h2 className="font-bold">개별 입주민 퇴거·연결 관리</h2>
    <Alert>퇴거는 명부를 퇴거 상태로 변경합니다. 연결 해제는 명부를 유지하며, 이후 기존 인증 절차로 다시 연결될 수 있습니다.</Alert>
    <form className="fixops-search-row flex items-end gap-2" onSubmit={e=>{e.preventDefault();if(!pending.current){setNotice("");setSearch(s=>({q:query.trim(),page:0,revision:s.revision+1}));}}}><div className="flex-1"><Field label="성명·동·호수 검색" value={query} maxLength={100} onChange={e=>setQuery(e.target.value)}/></div><Button type="submit" disabled={busy}>검색</Button><Button type="button" variant="secondary" disabled={busy} onClick={()=>{if(pending.current)return;setQuery("");setNotice("");setSearch(s=>({q:"",page:0,revision:s.revision+1}));}}>초기화</Button><Button type="button" variant="secondary" disabled={busy||result.loading} onClick={refresh}>새로고침</Button></form>
    {search.q&&<p className="break-words text-xs text-fixops-muted">적용된 검색어: {search.q}</p>}<MutationOutcomeNotice outcome={outcome} busy={busy||result.loading} lookupError={!!result.error} check="갱신된 명부에서 퇴거 또는 연결 해제 결과를 확인해 주세요."/>{notice&&<Alert tone="success">{notice}</Alert>}<ReadRetryNotice error={result.error} busy={busy||result.loading} onRetry={refresh}/>{result.loading&&<p role="status">조회 중…</p>}
    {!result.loading&&!result.error&&!result.items.length&&<p>{search.page>0?"현재 페이지에 항목이 없습니다. 처음 또는 이전 페이지를 이용해 주세요.":search.q?"검색 조건에 맞는 활성 명부가 없습니다.":"활성 명부가 없습니다."}</p>}
    {result.items.map(item=><div key={item.id} className="grid gap-2 border-t border-fixops-border py-3"><p className="font-semibold">{item.name} · {item.building_no} / {item.unit_no}</p><p className="text-sm text-fixops-muted">명부 #{item.id} · {item.connection_id==null?"미연결":`연결됨 · 회원 #${item.member_id}`}</p><div className="flex flex-wrap gap-2"><Button variant="secondary" disabled={busy||outcome.blocked||item.connection_id==null} onClick={()=>open(item,"DISCONNECT")}>연결 해제</Button><Button variant="danger" disabled={busy||outcome.blocked} onClick={()=>open(item,"MOVE_OUT")}>퇴거 처리</Button></div></div>)}
    <ListPager page={search.page} size={SIZE} count={result.items.length} maxPage={10000} loading={result.loading} error={!!result.error} busy={busy} onPage={page=>setSearch(s=>({...s,page,recovered:false}))}/>
    <Modal open={!!selected} title={selected?.action==="MOVE_OUT"?"개별 퇴거 확인":"세대 연결 해제 확인"} onClose={close} footer={<><Button variant="secondary" disabled={busy} onClick={close}>취소</Button><Button variant="danger" disabled={busy||outcome.blocked||!confirmed} onClick={decide}>{busy?"처리 중…":"확정"}</Button></>}>
      {selected&&<div className="grid gap-3"><p>{selected.item.name} · {selected.item.building_no} / {selected.item.unit_no}</p><Alert>선택한 명부의 연결 및 미사용 인증 수단을 폐기합니다. 다른 활성 세대 연결은 유지합니다. 연결된 회원의 모든 로그인 세션은 종료됩니다.</Alert><label className="flex gap-2 items-start text-sm"><input type="checkbox" checked={confirmed} disabled={busy} onChange={e=>setConfirmed(e.target.checked)}/>대상 입주민과 처리 유형을 확인했습니다.</label>{error&&<Alert tone="error">{error}</Alert>}</div>}
    </Modal>
  </Card>;
}
