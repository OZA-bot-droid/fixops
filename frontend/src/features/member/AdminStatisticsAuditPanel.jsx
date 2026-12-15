import {useEffect,useState} from "react";
import {Alert,Button,Card} from "../../components/ui";
import {get} from "../workorder/api/http";
import {explainError} from "../../api/errors";
import {validateStatisticsAuditPage} from "./statisticsAuditPolicy.mjs";
const LIMIT=50;
export default function AdminStatisticsAuditPanel({organizationId,complexId}){
 const [open,setOpen]=useState(false),[cursor,setCursor]=useState(null),[revision,setRevision]=useState(0);
 const [result,setResult]=useState(null),[error,setError]=useState("");
 useEffect(()=>{
  if(!open)return;
  const c=new AbortController();
  setResult(null);setError("");
  get("/work-orders/statistics/audit",{organizationId,complexId:complexId??undefined,beforeId:cursor??undefined,limit:LIMIT},c.signal)
   .then(v=>{if(!c.signal.aborted)setResult(validateStatisticsAuditPage(v,organizationId,complexId,cursor,LIMIT));})
   .catch(e=>{if(!c.signal.aborted){setResult(null);setError(explainError(e));}});
  return()=>c.abort();
 },[open,organizationId,complexId,cursor,revision]);
 function move(next){setResult(null);setError("");setCursor(next);setRevision(n=>n+1);}
 function toggle(){setResult(null);setError("");setCursor(null);setOpen(v=>!v);}
 return <Card className="mb-6 grid gap-3 p-6">
  <div className="flex flex-wrap items-center justify-between gap-2"><h2 className="font-bold">통계 조회 감사 기록 (대표 관리자)</h2><Button onClick={toggle}>{open?"닫기":"감사 기록 조회"}</Button></div>
  <p className="text-sm text-fixops-muted">현재 조직과 선택 단지의 통계 조회 성공·실패 기록입니다. 미확인 요청자의 ID는 표시하지 않습니다.</p>
  {open&&<><div className="flex flex-wrap gap-2"><Button onClick={()=>move(null)}>최신 기록</Button><Button onClick={()=>move(cursor)}>새로고침</Button><Button disabled={!result?.nextBeforeId} onClick={()=>move(result.nextBeforeId)}>다음 페이지</Button></div>
   {error?<Alert tone="error">{error}</Alert>:!result?<p role="status">감사 기록 조회 중…</p>:<>
   <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr>{["시각","요청자 이름","소속 ID","조회 기간","결과","실패 유형"].map(v=><th key={v} className="p-2">{v}</th>)}</tr></thead>
   <tbody>{result.items.map(x=><tr key={x.id} className="border-t"><td className="p-2 whitespace-nowrap">{new Date(x.occurredAt).toLocaleString("ko-KR")}</td><td>{x.actorId==null?"미확인":typeof x.actorName==="string"&&x.actorName.trim()?x.actorName:"이름 확인 불가"}</td><td>{x.membershipId??"미확인"}</td><td>{x.requestedDays}일</td><td>{x.outcome==="SUCCESS"?"성공":"실패"}</td><td>{x.failureType??"—"}</td></tr>)}</tbody></table></div>
   {!result.items.length&&<p>감사 기록이 없습니다.</p>}</>}
  </>}
 </Card>;
}
