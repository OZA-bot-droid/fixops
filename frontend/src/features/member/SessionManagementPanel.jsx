import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import api, { unwrap } from "../../api/client";
import { subscribe, getSnapshot, getGeneration, revokeRemoteSessions } from "../../api/authSession";
import { Alert, Button, Modal } from "../../components/ui";

const format = value => {
  if (!value) return "기록 없음";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "기록 없음" : date.toLocaleString("ko-KR");
};
function message(error) {
  const status = error?.response?.status;
  if (status === 429) return "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.";
  if (status === 404) return "이미 종료되었거나 조회할 수 없는 세션입니다. 목록을 갱신해 주세요.";
  if (status === 403 || status === 401) return "인증 상태를 확인해 주세요.";
  return "요청 결과를 확인하지 못했습니다. 목록을 새로고침한 뒤 다시 확인해 주세요.";
}
export default function SessionManagementPanel() {
  const auth = useSyncExternalStore(subscribe, getSnapshot);
  return auth.status === "authenticated" && auth.sessionId ? <SessionList key={auth.sessionId} sid={auth.sessionId}/> : null;
}
function SessionList({sid}) {
  const [sessions,setSessions] = useState(null);
  const [busy,setBusy] = useState(false);
  const [loading,setLoading] = useState(false);
  const [error,setError] = useState("");
  const [notice,setNotice] = useState("");
  const [target,setTarget] = useState(null);
  const alive = useRef(false), sequence = useRef(0), mutation = useRef(false), reading = useRef(false);
  const reload = useCallback(async () => {
    if (reading.current || !alive.current) return;
    reading.current = true;
    const seq = ++sequence.current, gen = getGeneration();
    const valid = () => alive.current && seq === sequence.current && gen === getGeneration();
    setLoading(true); setError("");
    try {
      const data = unwrap(await api.get("/members/sessions"));
      if (!Array.isArray(data?.sessions) || data.sessions.filter(s=>s.current && s.sessionId===sid).length!==1 || data.sessions.some(s=>!s.sessionId || Boolean(s.current)!==(s.sessionId===sid))) throw new Error("INVALID_SESSION_RESPONSE");
      if (valid()) setSessions(data.sessions);
    } catch(e) { if (valid()) {setSessions(null);setError(message(e));} }
    finally { if (seq===sequence.current) {reading.current=false;if(valid())setLoading(false);} }
  },[sid]);
  useEffect(()=>{alive.current=true;reload();return()=>{alive.current=false;++sequence.current;reading.current=false;};},[reload]);
  async function confirm() {
    if (!target || mutation.current || reading.current) return;
    mutation.current=true;setBusy(true);setError("");setNotice("");
    const gen=getGeneration();
    try {
      const count=await revokeRemoteSessions(target.all?null:target.sessionId,sid);
      if(alive.current && gen===getGeneration()) {setTarget(null);setNotice(`${count}개 로그인 세션을 종료했습니다.`);setSessions(null);await reload();}
    } catch(e) {
      if(alive.current && gen===getGeneration()) {setTarget(null);setSessions(null);await reload();if(alive.current && gen===getGeneration())setError(message(e));}
    } finally {mutation.current=false;if(alive.current)setBusy(false);}
  }
  const others=(sessions??[]).filter(s=>!s.current);
  const close=()=>{if(!mutation.current)setTarget(null);};
  return <section className="mt-6 grid gap-4 border-t border-fixops-border pt-6">
    <div className="flex flex-wrap items-center justify-between gap-3"><div><h3 className="text-sm font-semibold">로그인 기기 관리</h3><p className="mt-1 text-xs text-fixops-muted">현재 계정의 활성 로그인 세션을 관리합니다.</p></div><Button variant="secondary" size="sm" disabled={busy||loading||!!target} onClick={reload}>새로고침</Button></div>
    {error&&<Alert tone="error">{error}</Alert>}{notice&&<Alert tone="success">{notice}</Alert>}
    {loading&&<p role="status" className="text-sm text-fixops-muted">로그인 세션 확인 중…</p>}
    {sessions?.map(s=><div key={s.sessionId} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-fixops-border p-4"><div className="min-w-0 grid gap-1"><p className="break-all text-sm font-semibold">{s.deviceLabel==='Unknown'?'알 수 없는 기기':s.deviceLabel||'알 수 없는 기기'}</p>{s.current&&<span className="text-xs font-semibold text-emerald-700">현재 로그인 세션</span>}<p className="text-xs text-fixops-muted">로그인: {format(s.createdAt)}</p><p className="text-xs text-fixops-muted">마지막 인증 갱신: {format(s.lastRefreshedAt)}</p><p className="text-xs text-fixops-muted">만료: {format(s.expiresAt)}</p></div>{!s.current&&<Button size="sm" variant="danger" disabled={busy||loading||!!target} onClick={()=>{setNotice("");setTarget(s);}}>로그아웃</Button>}</div>)}
    {sessions&&others.length===0&&<p className="text-xs text-fixops-muted">다른 활성 로그인 세션이 없습니다.</p>}
    <Button variant="danger" disabled={!others.length||busy||loading||!!target} onClick={()=>{setNotice("");setTarget({all:true});}}>다른 모든 기기 로그아웃</Button>
    <Modal open={!!target} title="로그인 세션 종료" onClose={close} footer={<><Button variant="secondary" disabled={busy} onClick={close}>취소</Button><Button variant="danger" disabled={busy||loading} onClick={confirm}>{busy?"처리 중…":"로그아웃"}</Button></>}><Alert>{target?.all?"현재 세션을 제외한 모든 세션을 종료합니다.":`${target?.deviceLabel||'선택한 기기'}의 세션을 종료합니다.`} 현재 로그인은 유지됩니다.</Alert></Modal>
  </section>;
}
