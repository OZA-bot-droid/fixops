import {useEffect,useRef,useState} from "react";
import {Alert,Button,Card,Field} from "../../components/ui";
import {explainError} from "../../api/errors";
import * as api from "./organizationApi";
import { togglePermissionBundle } from "./adminPermissionEditor.mjs";
export default function AdminInvitationPanel({orgId,kind,complexes=[]}){
 const [email,setEmail]=useState(""),[ids,setIds]=useState([]),[rows,setRows]=useState([]),[page,setPage]=useState(0),[rev,setRev]=useState(0),[catalog,setCatalog]=useState(null),[edit,setEdit]=useState(null),[draft,setDraft]=useState({}),[token,setToken]=useState(null),[busy,setBusy]=useState(false),[error,setError]=useState(""),[loading,setLoading]=useState(true);
 const [lifecycle,setLifecycle]=useState(null);
 useEffect(()=>{const c=new AbortController();setLifecycle(null);api.adminLifecycleStatus(orgId,c.signal).then(v=>{if(!c.signal.aborted)setLifecycle(v)}).catch(()=>{if(!c.signal.aborted)setLifecycle(null)});return()=>c.abort()},[orgId]);
 const pending=useRef(false),mounted=useRef(false);
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false}},[]);
 useEffect(()=>{const c=new AbortController();setRows([]);setLoading(true);setCatalog(null);setEdit(null);
 Promise.all([api.listAdminInvitations(orgId,page,c.signal),api.adminCatalog(orgId,c.signal)]).then(([r,k])=>{if(!c.signal.aborted){if(!Array.isArray(r)||k.organizationKind!==kind||!Array.isArray(k.permissions)||!Array.isArray(k.bundles)||!Array.isArray(k.bundleItems))throw Error("INVALID_RESPONSE");setRows(r);setCatalog(k)}}).catch(e=>{if(!c.signal.aborted)setError(explainError(e))}).finally(()=>{if(!c.signal.aborted)setLoading(false)});
 return()=>c.abort()},[orgId,kind,page,rev]);
 const available=complexes.filter(c=>c.access_scope==="ADMIN");
 const toggle=(values,id)=>values.includes(id)?values.filter(v=>v!==id):[...values,id];
 async function run(fn){if(pending.current)return;pending.current=true;setBusy(true);setError("");try{await fn()}catch(e){if(mounted.current)setError(explainError(e))}finally{pending.current=false;if(mounted.current)setBusy(false)}}
 function loadDraft(d){const v={};for(const p of d.permissions){const k=p.complexId??"org";(v[k]??=[]).push(p.code)}setDraft(v);setEdit(d)}
 function refresh(){setEdit(null);setToken(null);setRev(v=>v+1)}
 const scopes=edit?[null,...edit.complexIds]:[];
 async function loadActive(r){const expected=await api.activeAdminState(orgId,String(r.accepted_by));loadDraft({id:String(r.id),target:String(r.accepted_by),expected,complexIds:expected.complexIds.map(String),permissions:expected.grants});}
 async function activate(r){const proposal=await api.adminInvitationPermissions(orgId,String(r.id));if(!proposal.permissions.length)throw Error("업무 권한을 먼저 설정하세요.");if(!window.confirm("수락한 관리자를 활성화할까요? 저장된 단지 및 업무 권한이 부여됩니다."))return;await api.activateAdmin(orgId,String(r.id),proposal.scopeVersion);refresh();}
 const choices=id=>catalog?.permissions.filter(p=>kind==="FACTORY"?p.factory_allowed===true:p.building_scope===(id===null?"ORG":"COMPLEX"))??[];
 return <Card className="grid gap-4 p-6">
 <h2 className="text-lg font-bold">위임 관리자 관리</h2>
 <Alert>{lifecycle?.enabled===true?"로컬 위임 관리자 활성화 가능":"위임 관리자 활성화 보류"} · 대표 이전은 지원하지 않습니다.</Alert>
 
 <Alert>초대 수락 후 OWNER가 업무 권한을 저장하고 관리자 활성화를 실행해야 실제 권한이 부여됩니다.</Alert>
 {error&&<Alert tone="error">{error}</Alert>}
 <form className="grid gap-3 rounded-xl border border-fixops-border p-4" onSubmit={e=>{e.preventDefault();run(async()=>{const r=await api.issueAdminInvitation(orgId,email.trim(),ids);if(mounted.current){setToken(r);setEmail("");setIds([]);setRev(v=>v+1)}})}}>
 <Field label="관리자 이메일" type="email" required maxLength={255} value={email} onChange={e=>setEmail(e.target.value)}/>
 {kind==="BUILDING"&&<fieldset><legend>담당 단지</legend>{available.map(c=><label className="block" key={c.id}><input type="checkbox" checked={ids.includes(String(c.id))} onChange={()=>setIds(v=>toggle(v,String(c.id)))}/> {c.display_name??c.name??c.id}</label>)}</fieldset>}
 <Button type="submit" disabled={busy||loading||!catalog||(kind==="BUILDING"&&!ids.length)}>관리자 초대</Button></form>
 {token&&<div><Alert tone="success">{token.emailSubmitted?"메일 제출 완료":"메일 제출 실패 또는 미설정: 초대 코드를 안전하게 전달하세요."}</Alert><Field label="최초 발급 초대 코드" readOnly value={token.token??""}/><Button onClick={()=>setToken(null)}>코드 닫기</Button></div>}
 <div className="flex gap-2"><Button disabled={busy||loading||page===0} onClick={()=>setPage(v=>v-1)}>이전</Button><Button disabled={busy||loading||rows.length<20} onClick={()=>setPage(v=>v+1)}>다음</Button><Button disabled={busy||loading} onClick={refresh}>새로고침</Button></div>
 {loading&&<p role="status">초대 조회 중…</p>}
 {rows.map(r=><div className="flex flex-wrap gap-2 items-center rounded-xl border border-fixops-border p-3" key={String(r.id)}><span>{r.email} · {r.status}</span>{r.status==="PENDING_ACTIVATION"&&lifecycle?.enabled===true&&<Button disabled={busy||!catalog} onClick={()=>run(()=>activate(r))}>관리자 활성화</Button>}{r.status==="ACTIVE"&&lifecycle?.enabled===true&&<><Button disabled={busy||!catalog} onClick={()=>run(()=>loadActive(r))}>활성 권한 변경</Button><Button variant="danger" disabled={busy} onClick={()=>run(async()=>{const expected=await api.activeAdminState(orgId,String(r.accepted_by));if(window.confirm("관리자의 모든 권한과 조직 소속을 회수할까요?")){await api.revokeActiveAdmin(orgId,String(r.accepted_by),expected);refresh()}})}>관리자 해제</Button></>}{["INVITED","PENDING_ACTIVATION"].includes(r.status)&&<><Button disabled={busy||!catalog} onClick={()=>run(async()=>loadDraft(await api.adminInvitationPermissions(orgId,String(r.id))))}>범위·권한 설정</Button><Button variant="danger" disabled={busy} onClick={()=>{if(window.confirm("이 관리자 초대를 취소할까요?"))run(async()=>{await api.revokeAdminInvitation(orgId,String(r.id));refresh()})}}>취소</Button></>}</div>)}
 {edit&&catalog&&<div className="grid gap-3 border-t pt-4"><h3 className="font-bold">{edit.target?"활성 권한 설정":"준비 권한 설정"}</h3>
 {kind==="BUILDING"&&<fieldset><legend>담당 단지 변경 (저장 시 권한 재조회)</legend>{available.map(c=><label className="block" key={c.id}><input type="checkbox" disabled={busy} checked={edit.complexIds.includes(String(c.id))} onChange={()=>{if(edit.target){setEdit(v=>({...v,complexIds:toggle(v.complexIds,String(c.id))}));return;}run(async()=>{await api.replaceAdminScope(orgId,edit.id,edit.scopeVersion,toggle(edit.complexIds,String(c.id)));loadDraft(await api.adminInvitationPermissions(orgId,edit.id))})}}/> {c.display_name??c.name??c.id}</label>)}</fieldset>}
 {scopes.map(id=>{const k=id??"org",perms=choices(id);return <fieldset key={k} className="grid gap-2 rounded-xl border border-fixops-border p-4"><legend className="px-2 font-semibold">{id===null?"조직 공통":(available.find(c=>String(c.id)===String(id))?.display_name??available.find(c=>String(c.id)===String(id))?.name??"단지 "+id)}</legend>
 {catalog.bundles.map(b=>{const codes=catalog.bundleItems.filter(i=>i.bundle_code===b.code).map(i=>i.permission_code);return codes.length&&codes.every(code=>perms.some(p=>p.code===code))?<button type="button" key={b.code} disabled={busy} aria-pressed={codes.every(code=>(draft[k]??[]).includes(code))} className={`rounded-lg border px-3 py-2 text-sm font-medium disabled:opacity-50 ${codes.every(code=>(draft[k]??[]).includes(code))?"border-fixops-primary bg-fixops-primary text-white":"border-fixops-border bg-white"}`} onClick={()=>setDraft(v=>({...v,[k]:togglePermissionBundle(v[k]??[],codes)}))}>{b.display_name} · {codes.every(code=>(draft[k]??[]).includes(code))?"ON":codes.some(code=>(draft[k]??[]).includes(code))?"일부":"OFF"}</button>:null})}
 {perms.map(p=><label className="flex cursor-pointer items-center justify-between gap-3 rounded-lg border border-fixops-border px-3 py-2" key={p.code}><span className="text-sm">{p.display_name}<span className="block text-xs text-fixops-muted">{p.code}</span></span><span className="flex items-center gap-2"><span className="text-xs">{(draft[k]??[]).includes(p.code)?"ON":"OFF"}</span><input type="checkbox" role="switch" className="h-5 w-5 accent-fixops-primary" disabled={busy} checked={(draft[k]??[]).includes(p.code)} onChange={()=>setDraft(v=>({...v,[k]:toggle(v[k]??[],p.code)}))}/></span></label>)}</fieldset>})}
 <Button disabled={busy} onClick={()=>run(async()=>{const selections=scopes.map(id=>({complexId:id,permissionCodes:draft[id??"org"]??[],bundleCodes:[]}));if(edit.target){await api.replaceActiveAdmin(orgId,edit.target,edit.expected,edit.complexIds,selections);refresh();}else{const d=await api.replaceAdminPermissions(orgId,edit.id,edit.scopeVersion,selections);loadDraft(d)}})}>{edit.target?"활성 권한 저장":"준비 권한 저장"}</Button><Button disabled={busy} onClick={()=>setEdit(null)}>닫기</Button></div>}
 </Card>
}
