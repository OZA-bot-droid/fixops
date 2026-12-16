import { useEffect, useState } from "react";
import api, { unwrap } from "../../api/client";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
import DataTable from "../../components/ui/DataTable";
import ListPager from "../../components/ui/ListPager";
import TabTransition from "../../components/ui/TabTransition";
import { explainError } from "../../api/errors";
import { validateReviewPage, reviewDate, reviewResultLabel, reviewSourceLabel } from "./platformReviewPolicy.mjs";

const SIZE = 20;
const paths = { organization: "/platform/organizations/history", complex: "/platform/complex-managements/history" };
const name = value => typeof value === "string" && value.trim() ? value : "확인 불가";
const kind = value => value === "BUILDING" ? "공동주택" : value === "FACTORY" ? "공장" : "확인 불가";
const resultStyle = { ACTIVE: "bg-emerald-50 text-emerald-700", REJECTED: "bg-red-50 text-red-700", UNKNOWN: "bg-amber-50 text-amber-800" };
function Result({ value }) {
  return <span className={`inline-flex rounded-full px-2.5 py-1 text-xs font-semibold ${resultStyle[value] || resultStyle.UNKNOWN}`}>{reviewResultLabel(value)}</span>;
}
function ReviewDetail({ row, onClose }) {
  const complex = row.review_type === "COMPLEX";
  const fields = [
    ["조직명", name(row.organization_name)],
    ["산업 유형", kind(row.organization_kind)],
    ...(complex ? [["단지명", name(row.complex_name)], ["도로명 주소", name(row.road_address)], ["K-apt", row.kapt_code || "수동 등록"]] : []),
    ["신청자", name(row.applicant_name)], ["신청 일시", reviewDate(row.requested_at)],
    ["심사자", name(row.reviewer_name)], ["심사 일시", reviewDate(row.reviewed_at)],
    ...(row.source === "LEGACY_ENDED" ? [["관리권 시작 시각", reviewDate(row.event_at)]] : []),
    ["기록 출처", reviewSourceLabel(row.source)],
    ...(complex ? [["동일 주소 별개 확인", row.address_collision_confirmed === true ? "확인 기록 있음" : row.address_collision_confirmed === false ? "별개 확인 기록 없음" : "확인 불가"]] : []),
  ];
  return <Modal open title="심사 내역 상세" description={complex ? row.complex_name : row.organization_name} onClose={onClose}
    footer={<Button variant="secondary" onClick={onClose}>닫기</Button>}>
    <div className="grid gap-4">
      <dl className="grid gap-3 rounded-xl bg-fixops-background p-4 text-sm">
        {fields.map(([label,value]) => <div key={label} className="grid grid-cols-[minmax(90px,1fr)_minmax(0,2fr)] items-start gap-3">
          <dt className="text-fixops-muted">{label}</dt><dd className="break-words text-right font-medium">{value}</dd>
        </div>)}
      </dl>
      <div className="flex items-center justify-between gap-2"><span className="font-semibold">심사 결과</span><Result value={row.review_result}/></div>
      <div className="grid gap-2"><h3 className="text-sm font-semibold">심사 사유</h3><p className="whitespace-pre-wrap break-words rounded-lg bg-fixops-background p-4 text-sm">{row.review_reason?.trim() || "기록 없음"}</p></div>
      {row.source === "LEGACY_ENDED" && <Alert>기존 관리권 종료 기록입니다. 최초 심사자·사유·일시가 덮어써졌을 수 있어 복원하지 않았습니다.</Alert>}
      {row.source === "LEGACY" && <Alert>마이그레이션 당시 남아 있던 정보입니다. 이름과 심사 정보가 실제 심사 시점과 다를 수 있습니다.</Alert>}
      {complex && row.review_result === "REJECTED" && <p className="text-xs text-fixops-muted">조직 개설 반려에 연동된 단지 자동 반려도 심사 처리 내역에 포함됩니다.</p>}
    </div>
  </Modal>;
}

function PlatformReviewHistory({ type }) {
  const [draft,setDraft] = useState({ q:"",status:"ALL",days:30 });
  const [query,setQuery] = useState({ ...draft,page:0,revision:0 });
  const [result,setResult] = useState({ items:[],hasNext:false,loading:true,error:"" });
  const [selected,setSelected] = useState(null);
  useEffect(() => {
    const controller = new AbortController();
    setResult({items:[],hasNext:false,loading:true,error:""});
    const {revision,...params} = query;
    api.get(paths[type],{params:{...params,size:SIZE},signal:controller.signal}).then(unwrap)
      .then(value => validateReviewPage(value,type,params.page,SIZE))
      .then(value => { if(!controller.signal.aborted) setResult({...value,loading:false,error:""}); })
      .catch(error => { if(!controller.signal.aborted) setResult({items:[],hasNext:false,loading:false,error:explainError(error)}); });
    return () => controller.abort();
  },[type,query]);
  const complex = type === "complex";
  function apply(event) {
    event.preventDefault();
    setSelected(null);
    setQuery(old=>({...draft,q:draft.q.trim(),page:0,revision:old.revision+1}));
  }
  const columns = [
    [complex ? "단지명" : "조직명", row=><span className="font-semibold">{name(complex ? row.complex_name : row.organization_name)}</span>],
    ...(complex ? [["신청 조직",row=>name(row.organization_name)],["도로명 주소",row=><span className="whitespace-normal">{name(row.road_address)}</span>],["K-apt",row=>row.kapt_code || "수동 등록"]] : [["산업 유형",row=>kind(row.organization_kind)]]),
    ["신청자",row=>name(row.applicant_name)], ["신청 일시",row=>reviewDate(row.requested_at)],
    ["심사자",row=>name(row.reviewer_name)], ["심사 일시",row=>reviewDate(row.reviewed_at)],
    ["결과",row=><Result value={row.review_result}/>], ["기록 출처",row=>reviewSourceLabel(row.source)],
  ];
  return <Card className="grid gap-4 p-6">
    <div className="flex flex-wrap items-center justify-between gap-2"><h2 className="font-bold">심사 내역</h2><Button variant="secondary" disabled={result.loading || !!selected} onClick={()=>setQuery(old=>({...old,revision:old.revision+1}))}>새로고침</Button></div>
    <Alert>심사 완료 내역을 조회합니다. 기존 저장 정보는 심사 당시 스냅샷이 아니며, 종료된 단지의 유실된 최초 정보는 확인 불가로 표시됩니다. 단지 자동 반려도 포함됩니다.</Alert>
    <form className="grid items-end gap-3 sm:grid-cols-2 xl:grid-cols-[minmax(200px,1fr)_160px_160px_auto]" onSubmit={apply}>
      <Field label="검색" placeholder="조직명, 단지명, 신청자, 심사자" value={draft.q} maxLength={100} onChange={e=>setDraft(v=>({...v,q:e.target.value}))}/>
      <Field label="심사 결과" as="select" value={draft.status} onChange={e=>setDraft(v=>({...v,status:e.target.value}))}>
        <option value="ALL">전체</option><option value="ACTIVE">승인</option><option value="REJECTED">반려</option>{complex&&<option value="UNKNOWN">최초 심사 확인 불가</option>}
      </Field>
      <Field label="조회 기간" as="select" value={draft.days} onChange={e=>setDraft(v=>({...v,days:Number(e.target.value)}))}>
        <option value={7}>최근 7일</option><option value={30}>최근 30일</option><option value={90}>최근 90일</option><option value={0}>전체 기간</option>
      </Field>
      <Button type="submit" disabled={result.loading || !!selected}>조회</Button>
    </form>
    {result.loading ? <p role="status">조회 중…</p> : result.error ? <Alert tone="error">{result.error}</Alert> :
      <DataTable label="심사 내역" emptyTitle="조회된 심사 내역이 없습니다." rows={result.items} columns={columns} getRowKey={row=>row.id} onOpen={setSelected}/>}
    <ListPager mode="array" page={query.page} size={SIZE} count={result.items.length} hasNext={result.hasNext}
      loading={result.loading} error={result.error} busy={!!selected} onPage={page=>setQuery(old=>({...old,page}))} label="심사 내역 페이지"/>
    {selected && <ReviewDetail row={selected} onClose={()=>setSelected(null)}/>}
  </Card>;
}

// Reuse the existing pending view, not a duplicate approval workflow.
export function PlatformReviewSection({type,blocked=false,onPending,children}) {
  const [tab,setTab] = useState("pending");
  function select(next) {
    if(blocked || next === tab) return;
    if(next === "pending") onPending?.();
    setTab(next);
  }
  return <div className="grid gap-4">
    <div role="group" aria-label="심사 목록 구분" className="flex overflow-x-auto border-b border-fixops-border">
      {[["pending","심사 대기"],["history","심사 내역"]].map(([id,label])=><button key={id} type="button" aria-pressed={tab===id} disabled={blocked}
        onClick={()=>select(id)} className={`shrink-0 whitespace-nowrap border-b-2 px-5 py-3 text-sm font-semibold transition-colors duration-200 motion-reduce:transition-none focus-visible:outline-2 focus-visible:outline-fixops-primary disabled:opacity-60 ${tab===id?"border-fixops-primary text-fixops-primary":"border-transparent text-fixops-muted hover:text-fixops-primary"}`}>{label}</button>)}
    </div>
    <TabTransition value={tab} className="grid gap-4">{tab==="pending" ? children : <PlatformReviewHistory key={type} type={type}/>}</TabTransition>
  </div>;
}
