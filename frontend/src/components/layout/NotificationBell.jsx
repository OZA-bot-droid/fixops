import "./NotificationBell.css";
import TabTransition from "../ui/TabTransition";
import ListPager from "../ui/ListPager";
import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { useNavigate } from "react-router-dom";
import { Alert, Button, EmptyState, Modal } from "../ui";
import { useToast } from "../ui/ToastProvider";
import { notificationToastGroups } from "../../api/notificationToastGroups.mjs";
import { getGeneration, getSnapshot } from "../../api/authSession";
import { explainError } from "../../api/errors";
import { notificationCount, notificationList, notificationRead, notificationReadAll, joinNotificationCount, joinNotificationList, joinNotificationRead, joinNotificationReadAll } from "../../api/notificationApi";
import { waitForNotificationChange } from "../../api/notificationSignal";
import { canShowNotifications, eventTitle, runNotificationLoop, reconcileNotificationToasts, abortableDelay, validId } from "../../api/notificationPolicy.mjs";
import { claimNotificationToast, notificationToastScope, browserToastStorage } from "../../api/notificationToastTabs.mjs";
import { workOrderLink } from "../../api/notificationHistory.mjs";
import { notificationResourceLabel, assetNotificationLink } from "../../api/notificationV4Presentation.mjs";
const notificationLink=(type,role)=>type==="ORGANIZATION_REQUESTED"&&role==="PLATFORM_ADMIN"?"/platform/organizations":["ORGANIZATION_APPROVED","ORGANIZATION_REJECTED"].includes(type)&&role==="PERSONAL_ORGANIZATION"?"/member/applications":assetNotificationLink(type,role)??workOrderLink(type,role);
export default function NotificationBell(props) {
  const {user} = props;
  const workAllowed = canShowNotifications(props);
  const organizationAllowed = props.organizationNoticeReady === true &&
    !!user && validId(user.id) && user.emailVerified === true &&
    (user.accountType ?? "PERSONAL") === "PERSONAL";
  if (!workAllowed && !organizationAllowed) return null;
  const workScope = workAllowed ? notificationToastScope(props) : null;
  const organizationScope = user && validId(user.id)
    ? JSON.stringify([String(user.id), "ORGANIZATION_LIFECYCLE", user.platformAdmin === true]) : null;
  const key = JSON.stringify([workScope, organizationScope, user?.accountType, user?.emailVerified]);
  return <UnifiedBell key={key} {...props} workAllowed={workAllowed}
    organizationAllowed={organizationAllowed} workScope={workScope} organizationScope={organizationScope} />;
}

// Keep both notification controllers mounted, with independent API scopes.
// Only the selected controller reads history while the single modal is open.
function UnifiedBell({user, organizationId, complexId, role, workAllowed,
  organizationAllowed, workScope, organizationScope}) {
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState("work");
  const selected = workAllowed && (!organizationAllowed || tab === "work") ? "work" : "organization";
  const work = useScopedNotifications({enabled: workAllowed,
    organizationId, complexId, role, toastScope: workScope,
    open: open && selected === "work", onClose: close});
  const organization = useScopedNotifications({enabled: organizationAllowed,
    organizationId: null, complexId: null,
    role: user?.platformAdmin === true ? "PLATFORM_ADMIN" : "PERSONAL_ORGANIZATION",
    toastScope: organizationScope, personalJoin: true,
    open: open && selected === "organization", onClose: close});
  const busy = work.busy || organization.busy;
  function close() { if (!busy) setOpen(false); }
  function show() {
    if (busy) return;
    if (workAllowed) work.resetForOpen();
    if (organizationAllowed) organization.resetForOpen();
    setOpen(true);
  }
  const visible = [workAllowed ? work : null, organizationAllowed ? organization : null].filter(Boolean);
  const count = visible.reduce((sum, item) => sum + (item.count ?? 0), 0);
  const incomplete = visible.some(item => item.count == null);
  const connectionError = visible.some(item => !!item.connectionError);
  const countText = count > 99 ? "99+" : `${count}${incomplete ? "+" : ""}`;
  const label = workAllowed && organizationAllowed ? "알림" : workAllowed ? "업무 알림" : "조직 개설 알림";
  const title = incomplete ? `${label} (일부 미읽음 개수 확인 중 또는 조회 실패${count ? `, 확인된 미읽음 ${count}개` : ""})` : `${label}, 미읽음 ${count}개`;
  const selectedController = selected === "work" ? work : organization;
  return <>
    <button type="button" aria-label={title} aria-haspopup="dialog" aria-expanded={open}
      title={title} onClick={show}
      className="relative ml-auto inline-flex size-11 shrink-0 items-center justify-center rounded-[9px] border border-fixops-border bg-white text-fixops-text hover:bg-fixops-background">
      <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9"/><path d="M10 21h4"/></svg>
      {count>0&&<span aria-hidden="true" className="absolute -right-1 -top-1 min-w-5 rounded-full bg-fixops-danger px-1 py-0.5 text-center text-[10px] font-bold leading-4 text-white">{countText}</span>}
      {connectionError&&<span aria-hidden="true" className="absolute -left-1 -top-1 rounded-full bg-amber-600 px-1.5 text-xs text-white">!</span>}
    </button>
    {createPortal(<Modal open={open} onClose={close} title={label} dialogClassName="fixops-notification-dialog"
      description={selected === "work" ? "현재 선택한 조직·단지의 알림 이력입니다." : "현재 개인 계정의 조직 개설 관련 알림 이력입니다."}>
      {workAllowed&&organizationAllowed&&<div role="group" aria-label="알림 유형" className="mb-4 grid grid-cols-2 gap-2">
        <Button type="button" variant={selected==="work"?"primary":"secondary"} aria-pressed={selected==="work"} className="transition-colors duration-200 ease-out motion-reduce:transition-none" disabled={busy} onClick={()=>setTab("work")}>업무 알림 ({work.count??"—"})</Button>
        <Button type="button" variant={selected==="organization"?"primary":"secondary"} aria-pressed={selected==="organization"} className="transition-colors duration-200 ease-out motion-reduce:transition-none" disabled={busy} onClick={()=>setTab("organization")}>조직 개설 알림 ({organization.count??"—"})</Button>
      </div>}
      <TabTransition value={selected} enabled={open}>{selectedController.panel}</TabTransition>
    </Modal>,document.body)}
  </>;
}
function displayDate(value){
  if(value==null)return "—";
  const date=new Date(value);
  return Number.isNaN(date.getTime())?"—":date.toLocaleString("ko-KR");
}
const empty=()=>({items:[],nextCursor:null,loading:true,error:""});
function useScopedNotifications({enabled,organizationId,complexId,role,toastScope,personalJoin=false,open,onClose}){
  const readCount=personalJoin?joinNotificationCount:notificationCount;
  const readList=personalJoin?joinNotificationList:notificationList;
  const markOne=personalJoin?joinNotificationRead:notificationRead;
  const markAll=personalJoin?joinNotificationReadAll:notificationReadAll;
  const navigate=useNavigate();
  const {notify}=useToast();
  const notificationBaseline=useRef(null);
  const lastCount=useRef(null), lastRenderedCount=useRef(null);
  const [count,setCount]=useState(null);
  const [connectionError,setConnectionError]=useState("");
  const [revision,setRevision]=useState(0),[retry,setRetry]=useState(0),[restart,setRestart]=useState(0);
  const [unreadOnly,setUnreadOnly]=useState(false),[cursors,setCursors]=useState([null]);
  const [list,setList]=useState(empty),[busy,setBusy]=useState(false),[confirmAll,setConfirmAll]=useState(false);
  const [mutationError,setMutationError]=useState(""),[notice,setNotice]=useState("");
  const pending=useRef(null), listRequest=useRef(null), loopRequest=useRef(null);
  const before=cursors.at(-1);
  useEffect(()=>()=>{pending.current?.abort();},[]);
  useEffect(()=>{
    if(!enabled)return;
    const controller=new AbortController(), generation=getGeneration();loopRequest.current=controller;
    runNotificationLoop({signal:controller.signal,current:()=>generation===getGeneration()&&getSnapshot().status==="authenticated",
      readCount:async (signal,{reconcile})=>{
        const count=await readCount(organizationId,complexId,signal);
        // Reconcile on signals, count changes, and periodic fallback even if count stays unchanged.
        if(!reconcile && notificationBaseline.current!==null && lastCount.current===count)return count;
        const page=await readList(organizationId,complexId,signal);
        if(signal.aborted||generation!==getGeneration()||getSnapshot().status!=="authenticated")return count;
        const {cursor,fresh}=reconcileNotificationToasts(notificationBaseline.current,page.items,20);
        notificationBaseline.current=cursor;
        lastCount.current=count;
        const current=()=>!signal.aborted&&generation===getGeneration()&&getSnapshot().status==="authenticated";
        const claimedRows=[];
        for(const row of fresh){
          const claimed=await claimNotificationToast({scope:toastScope,id:row.id,current,locks:globalThis.navigator?.locks,storage:browserToastStorage()});
          if(claimed&&current())claimedRows.push(row);
        }
        for(const group of notificationToastGroups(claimedRows).slice(-3)){
          if(current())notify(group.message,group.options);
        }
        return count;
      },wait:personalJoin?async signal=>{await abortableDelay(10000,signal);return true;}:waitForNotificationChange,
      onCount:(value,{reconcile})=>{setCount(value);setConnectionError("");if(reconcile||lastRenderedCount.current!==value)setRevision(v=>v+1);lastRenderedCount.current=value;},
      onError:error=>{setCount(null);setConnectionError(explainError(error));}
    });
    return ()=>controller.abort();
  },[enabled,organizationId,complexId,restart,notify,toastScope]);
  useEffect(()=>{
    if(!enabled||!open||busy)return;
    const controller=new AbortController(), generation=getGeneration();listRequest.current=controller;
    const current=()=>!controller.signal.aborted&&generation===getGeneration()&&getSnapshot().status==="authenticated";
    setList(old=>({...old,loading:true,error:""}));
    readList(organizationId,complexId,controller.signal,{before,unreadOnly}).then(data=>{
      if(current()) {setList({...data,loading:false,error:""});}
    }).catch(error=>{if(current())setList({items:[],nextCursor:null,loading:false,error:explainError(error)});});
    return ()=>controller.abort();
  },[enabled,open,revision,retry,organizationId,complexId,before,unreadOnly,busy]);
  function changePage(next){if(pending.current)return;listRequest.current?.abort();setList(empty());setCursors(next);setConfirmAll(false);}
  function filter(value){if(pending.current||value===unreadOnly)return;listRequest.current?.abort();setList(empty());setCursors([null]);setUnreadOnly(value);setConfirmAll(false);}
  function refresh(){if(pending.current)return;listRequest.current?.abort();setList(empty());setRetry(v=>v+1);loopRequest.current?.abort();setRestart(v=>v+1);setConfirmAll(false);}
  function resetForOpen(){listRequest.current?.abort();setList(empty());setCursors([null]);setUnreadOnly(false);setConfirmAll(false);}
  function close(){if(pending.current)return;listRequest.current?.abort();setConfirmAll(false);onClose();}
  async function mark(id=null){
    if(!enabled||!open||pending.current||list.loading||list.error||mutationError||(!id&&!confirmAll))return;
    const controller=new AbortController(),generation=getGeneration();pending.current=controller;
    const current=()=>!controller.signal.aborted&&generation===getGeneration()&&getSnapshot().status==="authenticated";
    listRequest.current?.abort();loopRequest.current?.abort();setBusy(true);setNotice("");setMutationError("");setConfirmAll(false);
    try{
      if(id===null){const updated=await markAll(organizationId,complexId,controller.signal);if(current())setNotice(`${updated}개의 알림을 읽음 처리했습니다.`);}
      else {await markOne(organizationId,complexId,id,controller.signal);if(current())setNotice("읽음 처리했습니다.");}
    }catch(error){if(current())setMutationError(`${explainError(error)} 처리 결과가 불명확할 수 있습니다. 목록을 다시 조회한 후 확인해 주세요.`);}
    finally{
      if(pending.current===controller)pending.current=null;
      if(current()){setCount(null);setList(empty());setCursors([null]);setBusy(false);setRestart(v=>v+1);setRetry(v=>v+1);}
    }
  }
  const disabled=busy||list.loading||!!list.error||!!mutationError;
  const panel=(
      <div className="grid gap-3" aria-busy={busy||list.loading}>
        <div className="flex flex-wrap items-center justify-between gap-2"><p className="text-sm text-fixops-muted">{count==null?"미읽음 개수 확인 불가":`미읽음 ${count}개`}</p><Button size="sm" variant="secondary" disabled={busy||list.loading} onClick={refresh}>목록 다시 조회</Button></div>
        <div className="flex flex-wrap gap-2"><Button size="sm" variant={unreadOnly?"secondary":"primary"} aria-pressed={!unreadOnly} disabled={busy} onClick={()=>filter(false)}>전체</Button><Button size="sm" variant={unreadOnly?"primary":"secondary"} aria-pressed={unreadOnly} disabled={busy} onClick={()=>filter(true)}>미읽음</Button><Button size="sm" variant="secondary" disabled={disabled||count==null||count===0} onClick={()=>setConfirmAll(true)}>모두 읽음</Button></div>
        {confirmAll&&<div className="grid gap-2 rounded-xl border border-fixops-border p-3"><Alert tone="warning">{personalJoin ? "현재 계정의 모든 미읽음 조직 개설 알림을 처리합니다. 다른 페이지의 알림도 포함됩니다." : "현재 조직·단지의 모든 미읽음 업무 알림을 처리합니다. 다른 페이지의 알림도 포함됩니다."}</Alert><div className="flex flex-wrap justify-end gap-2"><Button size="sm" variant="secondary" onClick={()=>setConfirmAll(false)}>취소</Button><Button size="sm" disabled={disabled} onClick={()=>mark()}>읽음 확인</Button></div></div>}
        {connectionError&&<Alert tone="warning">실시간 알림 갱신을 확인하지 못했습니다. {connectionError}</Alert>}
        {mutationError&&<><Alert tone="error">{mutationError}</Alert><Button size="sm" variant="secondary" disabled={busy||list.loading||!!list.error||count==null} onClick={()=>setMutationError("")}>결과 확인 완료</Button></>}{notice&&<Alert tone="success">{notice}</Alert>}
        <div key={JSON.stringify([personalJoin,unreadOnly,before])} className="fixops-notification-scroll" role="region" aria-label="알림 목록 스크롤 영역" tabIndex={0}>
        {list.loading&&<p role="status" className="text-sm text-fixops-muted">알림 조회 중…</p>}
        {list.error?<Alert tone="error">{list.error}</Alert>:!list.items.length&&!list.loading?<EmptyState title={unreadOnly?"미읽음 알림이 없습니다.":"알림이 없습니다."}/>:<ul className="grid gap-2" aria-label="알림 이력">{list.items.map(row=><li key={row.id} className={`grid gap-2 rounded-xl border border-fixops-border p-3 ${row.read_at==null?"bg-blue-50":"bg-white"}`}><div className="flex items-start gap-3"><div className="min-w-0 flex-1"><p className="break-words text-sm font-semibold">{eventTitle(row.event_type)}{row.event_type==="MEMBER_JOIN_DECIDED"?(row.decision==="APPROVED"?" (승인)":row.decision==="REJECTED"?" (반려)":""):""}</p><p className="mt-1 text-xs text-fixops-muted">{[notificationResourceLabel(row.event_type,row.resource_id,row.resource_name),displayDate(row.created_at)].filter(Boolean).join(" · ")}</p></div><span className="shrink-0 text-xs text-fixops-muted">{row.read_at==null?"미읽음":"읽음"}</span></div><div className="flex flex-wrap gap-2 justify-end">{row.read_at==null&&<Button size="sm" variant="secondary" disabled={disabled} onClick={()=>mark(row.id)}>읽음 처리</Button>}{notificationLink(row.event_type,role)&&<Button size="sm" variant="ghost" disabled={busy||list.loading} onClick={()=>{close();navigate(notificationLink(row.event_type,role));}}>관련 업무 목록</Button>}</div></li>)}</ul>}
        </div>
        <ListPager mode="cursor" label="알림 이력 페이지" page={cursors.length-1} count={list.items.length} loading={list.loading} error={list.error} busy={busy} hasNext={!!list.nextCursor} onFirst={()=>changePage([null])} onPrev={()=>changePage(cursors.slice(0,-1))} onNext={()=>changePage([...cursors,list.nextCursor])}/>
      </div>
    );
  return {count,connectionError,busy,panel,resetForOpen};
}
