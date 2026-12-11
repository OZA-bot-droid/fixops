import {useEffect,useRef,useState} from "react";
import api,{unwrap} from "../../api/client";
import {Alert,Button,Modal} from "../../components/ui";
import {explainError} from "../../api/errors";
import {useToast} from "../../components/ui/ToastProvider";
const active=j=>j&&["PENDING","RUNNING"].includes(j.status);
function requestUuid(){
  if(globalThis.crypto?.randomUUID)return globalThis.crypto.randomUUID();
  const b=globalThis.crypto.getRandomValues(new Uint8Array(16));b[6]=(b[6]&15)|64;b[8]=(b[8]&63)|128;
  const h=Array.from(b,x=>x.toString(16).padStart(2,"0")).join("");return `${h.slice(0,8)}-${h.slice(8,12)}-${h.slice(12,16)}-${h.slice(16,20)}-${h.slice(20)}`;
}
const labels={PENDING:"처리 대기",RUNNING:"생성 중",COMPLETED:"생성 완료",PARTIALLY_COMPLETED:"완료 (일부 실패)",FAILED:"작업 실패",CANCELLED:"중단",CREATED:"생성 성공",SKIPPED:"기존 계정"};
const reasons={LOCATION_CHANGED:"세대 정보 변경",LOCATION_SCOPE_CONFLICT:"다른 단지에 등록된 위치",DEPENDENCY_UNAVAILABLE:"설비 서비스 연결 실패",TRANSIENT_FAILURE:"일시적인 서버 오류",ORG_ACCESS_DENIED:"생성 권한 변경",PROCESSING_FAILURE:"서버 처리 오류"};
export default function HouseholdBatchPanel({base,onChanged,disabled}){
  const [jobs,setJobs]=useState([]),[selected,setSelected]=useState(null),[preview,setPreview]=useState(null),[busy,setBusy]=useState(false),[error,setError]=useState(""),[pollError,setPollError]=useState(""),[detail,setDetail]=useState(false),[filter,setFilter]=useState("FAILED"),[page,setPage]=useState(0),[items,setItems]=useState([]),[total,setTotal]=useState(0),[detailError,setDetailError]=useState(""),[reload,setReload]=useState(0);
  const {notify}=useToast(),lock=useRef(false),request=useRef(null),previous=useRef(null),callback=useRef(onChanged),toast=useRef(notify),mounted=useRef(true);
  callback.current=onChanged;toast.current=notify;
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  const current=jobs.find(j=>j.jobId===selected)||jobs[0]||null;
  useEffect(()=>{
    let stopped=false,timer;const controller=new AbortController();
    async function poll(){
      try{
        const result=unwrap(await api.get(base+"/batch",{signal:controller.signal}));
        if(stopped)return;
        if(!Array.isArray(result?.items))throw new Error("INVALID_RESPONSE");
        const newest=result.items[0];
        if(newest&&previous.current?.jobId===newest.jobId&&active(previous.current)&&!active(newest)){
          callback.current?.();toast.current?.(`세대 계정 생성 결과: 성공 ${newest.successCount} · 기존 ${newest.skippedCount} · 실패 ${newest.failedCount}`,{tone:newest.failedCount?"warning":"success"});
        }
        previous.current=newest;setJobs(result.items);setPollError("");
      }catch(e){if(!stopped)setPollError("작업 상태 조회 실패: "+explainError(e));}
      if(!stopped)timer=setTimeout(poll,2000);
    }
    poll();return()=>{stopped=true;clearTimeout(timer);controller.abort();};
  },[base,reload]);
  useEffect(()=>{
    if(!detail||!current)return;
    const controller=new AbortController();setItems([]);setDetailError("");
    api.get(base+`/batch/${current.jobId}/items`,{params:{status:filter,page,size:50},signal:controller.signal}).then(unwrap).then(v=>{if(!controller.signal.aborted){setItems(v.items);setTotal(v.total);}}).catch(e=>{if(!controller.signal.aborted)setDetailError(explainError(e));});
    return()=>controller.abort();
  },[base,current?.jobId,current?.processedCount,current?.status,detail,filter,page]);
  async function action(fn){if(lock.current)return;lock.current=true;setBusy(true);setError("");try{await fn();}catch(e){if(mounted.current)setError(explainError(e));}finally{lock.current=false;if(mounted.current)setBusy(false);}}
  function showPreview(){action(async()=>{const v=unwrap(await api.post(base+"/batch/preview",{}));if(mounted.current)setPreview(v);});}
  function submit(){action(async()=>{
    // Persist request key for ambiguous network failures and reloads; do not persist credentials.
    const storageKey=`fixops:household-batch:${base}`;
    let key=request.current;try{key=key||sessionStorage.getItem(storageKey);}catch{}
    if(!key){key=requestUuid();request.current=key;try{sessionStorage.setItem(storageKey,key);}catch{}}
    try{const v=unwrap(await api.post(base+"/batch",{requestKey:key},{retryAfterAuth:true}));request.current=null;try{sessionStorage.removeItem(storageKey);}catch{}if(mounted.current){setPreview(null);setSelected(v.jobId);setJobs(old=>[v,...old.filter(j=>j.jobId!==v.jobId)]);setReload(x=>x+1);if(!active(v))callback.current?.();}}
    catch(e){if(mounted.current){setReload(x=>x+1);setError("요청 결과 확인 필요: 같은 요청 키로 다시 시도할 수 있습니다. "+explainError(e));}}
  });}
  function mutate(kind){if(!current)return;const id=current.jobId;action(async()=>{const v=unwrap(await api.post(base+`/batch/${id}/${kind}`,{}));if(mounted.current){setJobs(old=>old.map(j=>j.jobId===id?v:j));setReload(x=>x+1);callback.current?.();}});}
  const progress=current?.totalCount?Math.floor((current.processedCount)*100/current.totalCount):0;
  return <section className="grid gap-3 rounded-lg border border-fixops-border p-4" aria-label="세대 계정 일괄 생성 작업">
    <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-semibold">세대 계정 일괄 생성</h3><Button disabled={disabled||busy||!!pollError||jobs.some(active)} onClick={showPreview}>생성 대상 확인</Button></div>
    {error&&<Alert tone="error">{error}</Alert>}{pollError&&<Alert tone="error">{pollError}</Alert>}
    {current&&<><label className="text-sm">최근 작업<select className="ml-2 rounded border border-fixops-border p-2" value={current.jobId} onChange={e=>{setSelected(e.target.value);setPage(0);}}>{jobs.map(j=><option key={j.jobId} value={j.jobId}>{new Date(j.createdAt).toLocaleString("ko-KR")} · {labels[j.status]||j.status}</option>)}</select></label>
      <div className="flex justify-between text-sm"><strong>{labels[current.status]||current.status}</strong><span>{current.processedCount.toLocaleString()} / {current.totalCount.toLocaleString()}건 처리 · {progress}%</span></div>
      <div role="progressbar" aria-label="일괄 생성 진행률" aria-valuenow={progress} aria-valuemin={0} aria-valuemax={100} className="h-3 overflow-hidden rounded-full bg-slate-200"><div className="h-full bg-teal-600 transition-all" style={{width:`${progress}%`}}/></div>
      <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">{[["신규 생성","successCount"],["기존 계정","skippedCount"],["실패·검토","failedCount"],["대기","pendingCount"],["중단","cancelledCount"]].map(([label,key])=><div key={key} className="rounded border border-fixops-border p-2"><p className="text-xs text-fixops-muted">{label}</p><strong className="text-lg tabular-nums">{current[key].toLocaleString()}</strong></div>)}</div>
      {active(current)&&<p className="text-xs text-fixops-muted">다른 메뉴로 이동해도 서버에서 작업이 계속됩니다.</p>}
      <div className="flex flex-wrap gap-2"><Button variant="secondary" onClick={()=>{setDetail(v=>!v);setPage(0);}}>상세 결과</Button><Button variant="secondary" onClick={()=>setReload(x=>x+1)}>상태 갱신</Button>{active(current)&&<Button variant="danger" disabled={busy} onClick={()=>{if(window.confirm("아직 처리되지 않은 세대만 중단합니다. 이미 생성된 계정은 유지됩니다."))mutate("cancel");}}>작업 중단</Button>}{!active(current)&&current.retryableCount>0&&<Button disabled={busy||jobs.some(active)} onClick={()=>mutate("retry")}>실패 {current.retryableCount}건 재처리</Button>}</div>
      {detail&&<div className="grid gap-2"><select aria-label="결과 상태" className="rounded border border-fixops-border p-2" value={filter} onChange={e=>{setFilter(e.target.value);setPage(0);}}>{[["ALL","전체"],["FAILED","실패·검토"],["CREATED","신규 생성"],["SKIPPED","기존 계정"],["PENDING","대기"],["CANCELLED","중단"]].map(([v,l])=><option key={v} value={v}>{l}</option>)}</select>{detailError&&<Alert tone="error">{detailError}</Alert>}<div className="overflow-auto max-h-96"><table className="w-full text-left text-sm"><thead><tr><th>동·호수</th><th>상태</th><th>사유</th></tr></thead><tbody>{items.map(i=><tr key={i.location_id} className="border-t border-fixops-border"><td className="py-2">{i.building_no} / {i.unit_no}</td><td>{labels[i.status]||i.status}</td><td>{reasons[i.error_code]||"—"}</td></tr>)}</tbody></table></div><div className="flex items-center justify-between"><Button variant="secondary" disabled={page===0} onClick={()=>setPage(x=>x-1)}>이전</Button><span>{page+1} / {Math.max(1,Math.ceil(total/50))} · {total}건</span><Button variant="secondary" disabled={(page+1)*50>=total} onClick={()=>setPage(x=>x+1)}>다음</Button></div></div>}
    </>}
    <Modal open={!!preview} title="세대 계정 일괄 생성 확인" onClose={()=>{if(!busy)setPreview(null);}} footer={<><Button variant="secondary" disabled={busy} onClick={()=>setPreview(null)}>닫기</Button><Button disabled={busy||!preview} onClick={submit}>일괄 생성 요청</Button></>}>
      {preview&&<div className="grid gap-2 text-sm"><p>전체 세대: {preview.totalCount.toLocaleString()}건</p><p>신규 생성 가능: {preview.newCount.toLocaleString()}건</p><p>기존 계정 유지: {preview.skippedCount.toLocaleString()}건</p><p>검토 필요: {preview.reviewCount.toLocaleString()}건</p><p className="text-fixops-muted">작업 등록 시 최신 대상과 권한을 다시 확인합니다. 활성화 코드는 자동 발급되지 않습니다.</p>{error&&<Alert tone="error">{error}</Alert>}</div>}
    </Modal>
  </section>;
}
