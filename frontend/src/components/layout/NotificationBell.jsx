import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { Alert, Button, EmptyState, Modal } from "../ui";
import { getGeneration, getSnapshot } from "../../api/authSession";
import { explainError } from "../../api/errors";
import { notificationCount, notificationList } from "../../api/notificationApi";
import { waitForNotificationChange } from "../../api/notificationSignal";
import { canShowNotifications, eventTitle, runNotificationLoop } from "../../api/notificationPolicy.mjs";

export default function NotificationBell(props){
  if(!canShowNotifications(props))return null;
  const {user,organizationId,membershipId,role,kind,complexId}=props;
  return <ScopedBell key={JSON.stringify([user.id,organizationId,membershipId,role,kind,complexId])} organizationId={organizationId} complexId={complexId}/>;
}
function displayDate(value){
  if(value==null)return "—";
  const date=new Date(value);
  return Number.isNaN(date.getTime())?"—":date.toLocaleString("ko-KR");
}
function ScopedBell({organizationId,complexId}){
  const [open,setOpen]=useState(false);
  const [count,setCount]=useState(null);
  const [connectionError,setConnectionError]=useState("");
  const [revision,setRevision]=useState(0);
  const [retry,setRetry]=useState(0);
  const [list,setList]=useState({items:[],nextCursor:null,loading:true,error:""});
  useEffect(()=>{
    const controller=new AbortController(), generation=getGeneration();
    runNotificationLoop({signal:controller.signal,current:()=>generation===getGeneration()&&getSnapshot().status==="authenticated",
      readCount:signal=>notificationCount(organizationId,complexId,signal),wait:waitForNotificationChange,
      onCount:value=>{setCount(value);setConnectionError("");setRevision(v=>v+1);},
      onError:error=>{setCount(null);setConnectionError(explainError(error));}
    });
    return ()=>controller.abort();
  },[organizationId,complexId]);
  useEffect(()=>{
    if(!open)return;
    const controller=new AbortController(), generation=getGeneration();
    const current=()=>!controller.signal.aborted&&generation===getGeneration()&&getSnapshot().status==="authenticated";
    setList({items:[],nextCursor:null,loading:true,error:""});
    notificationList(organizationId,complexId,controller.signal).then(data=>{
      if(current())setList({...data,loading:false,error:""});
    }).catch(error=>{if(current())setList({items:[],nextCursor:null,loading:false,error:explainError(error)});});
    return ()=>controller.abort();
  },[open,revision,retry,organizationId,complexId]);
  const title=count==null?"알림 (미읽음 개수 확인 중 또는 조회 실패)":`알림, 미읽음 ${count}개`;
  return <>
    <button type="button" aria-label={title} aria-haspopup="dialog" aria-expanded={open} title={title} onClick={()=>{setList({items:[],nextCursor:null,loading:true,error:""});setOpen(true);}} className="relative ml-auto inline-flex size-11 shrink-0 items-center justify-center rounded-[9px] border border-fixops-border bg-white text-fixops-text hover:bg-fixops-background">
      <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9"/><path d="M10 21h4"/></svg>
      {count>0&&<span aria-hidden="true" className="absolute -right-1 -top-1 min-w-5 rounded-full bg-fixops-danger px-1 py-0.5 text-center text-[10px] font-bold leading-4 text-white">{count>99?"99+":count}</span>}
      {connectionError&&<span aria-hidden="true" className="absolute -right-1 -top-1 rounded-full bg-amber-600 px-1.5 text-xs text-white">!</span>}
    </button>
    {open&&createPortal(<Modal open onClose={()=>setOpen(false)} title="업무 알림" description="현재 선택한 조직·단지의 최근 알림입니다.">
      <div className="grid gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2"><p className="text-sm text-fixops-muted">{count==null?"미읽음 개수 확인 불가":`미읽음 ${count}개`}</p><Button size="sm" variant="secondary" disabled={list.loading} onClick={()=>setRetry(v=>v+1)}>목록 다시 조회</Button></div>
        {connectionError&&<Alert tone="warning">실시간 알림 갱신을 확인하지 못했습니다. {connectionError}</Alert>}
        {list.loading?<p role="status" className="py-4 text-sm text-fixops-muted">알림 조회 중…</p>:list.error?<Alert tone="error">{list.error}</Alert>:!list.items.length?<EmptyState title="알림이 없습니다."/>:<ul className="grid gap-2" aria-label="최근 알림">{list.items.map(row=><li key={row.id} className={`flex items-start gap-3 rounded-xl border border-fixops-border p-3 ${row.read_at==null?"bg-blue-50":"bg-white"}`}><div className="min-w-0 flex-1"><p className="break-words text-sm font-semibold">{eventTitle(row.event_type)}</p><p className="mt-1 text-xs text-fixops-muted">업무 #{row.resource_id} · {displayDate(row.created_at)}</p></div><span className="shrink-0 text-xs text-fixops-muted">{row.read_at==null?"미읽음":"읽음"}</span></li>)}</ul>}
        {!list.loading&&!list.error&&list.nextCursor!=null&&<p className="text-xs text-fixops-muted">최근 20건만 표시합니다. 전체 이력은 후속 단계에서 지원합니다.</p>}
      </div>
    </Modal>,document.body)}
  </>;
}
