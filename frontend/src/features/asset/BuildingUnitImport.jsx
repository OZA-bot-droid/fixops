import { useEffect, useMemo, useState, useRef } from "react";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { previewBuildingUnits, commitBuildingUnits, getBuildingRegisterHint } from "./locationApi";
import { VIRTUAL_NO_DONG_CODE, VIRTUAL_NO_DONG_LABEL } from "./locationRules";

const order=(a,b)=>String(a).localeCompare(String(b),"ko",{numeric:true})||String(a).localeCompare(String(b),"ko");
const buildingLabel=unit=>unit.virtualBuilding?VIRTUAL_NO_DONG_LABEL:(unit.buildingName||unit.buildingNo);
const empty={sigunguCd:"",bjdongCd:"",platGbCd:"0",bun:"",ji:"0"};
function lookupErrorMessage(error){
  // 외부 조회나 권한 확인이 잠시 실패한 경우, 사용자가 취할 다음 행동을 안내한다.
  if(error?.response?.status===503)return "조회가 잠시 지연되고 있습니다. 잠시 대기 후 다시 시도해 주세요.";
  return explainError(error);
}
export default function BuildingUnitImport({organizationId,complexId,complex,roots,onImported,locationsLoading,locationsError,hasLocations}){
  const [parcel,setParcel]=useState(empty);
  const [root,setRoot]=useState("");
  const [preview,setPreview]=useState(null);
  const [selected,setSelected]=useState([]);
  const [reviewChoices,setReviewChoices]=useState({});
  const [tab,setTab]=useState("auto");
  const reviews=Object.entries(reviewChoices).filter(([,action])=>action).map(([recordId,action])=>({recordId,action}));
  const reviewUnits=reviews.filter(x=>x.action==="UNIT").length;
  const reviewCommon=reviews.filter(x=>x.action==="COMMON_AREA").length;
  const [confirmed,setConfirmed]=useState(false);
  const [operation,setOperation]=useState("");
  const busy=!!operation;
  const inFlight=useRef(false);
  const [result,setResult]=useState(null);
  const [expanded,setExpanded]=useState(!hasLocations);
  const [buildingFilter,setBuildingFilter]=useState("");
  const effectiveRoot=roots.length===1?String(roots[0].id):roots.some(x=>String(x.id)===root)?root:"";
  const [confirmedRoot,setConfirmedRoot]=useState("");
  const groups=useMemo(()=>{
    const byBuilding=new Map();
    for(const unit of preview?.units??[]){
      if(!byBuilding.has(unit.buildingNo))byBuilding.set(unit.buildingNo,[]);
      byBuilding.get(unit.buildingNo).push(unit);
    }
    return [...byBuilding].sort(([a],[b])=>a===VIRTUAL_NO_DONG_CODE?1:b===VIRTUAL_NO_DONG_CODE?-1:order(a,b))
      .map(([code,units])=>({code,units:units.sort((a,b)=>order(a.unitNo,b.unitNo)||order(a.recordId,b.recordId))}));
  },[preview]);
  const visibleUnits=useMemo(()=>groups.filter(g=>!buildingFilter||g.code===buildingFilter).flatMap(g=>g.units),[groups,buildingFilter]);
  const selectedSet=useMemo(()=>new Set(selected),[selected]);
  const emptyCandidateMessage=preview?.sourceCount===0
    ? "해당 지번에서 공식 전유부 자료를 찾지 못했습니다. 지번과 대지 구분을 확인해 주세요."
    : preview?.existingUnitCount>0
      ? `신규 등록할 세대가 없습니다. 이미 등록된 세대 ${preview.existingUnitCount}건은 제외했습니다. 검토 항목은 위 목록에서 확인해 주세요.`
      : "자동 등록 가능한 주거 세대가 없습니다. 제외 및 검토 필요 항목을 확인해 주세요.";
  const [error,setError]=useState("");
  const [notice,setNotice]=useState("");
  const [page,setPage]=useState(0);
  const [excludedPage,setExcludedPage]=useState(0);
  const [lookedUp,setLookedUp]=useState(null);
  const blockers=[
    ...(locationsLoading?["위치 목록 조회 중"]:locationsError?["위치 목록 조회 실패 — 새로고침 필요"]:!roots.length?["단지 루트 등록 필요"]:!effectiveRoot?["등록할 단지 루트 선택 필요"]:[]),
    ...(!selected.length&&!reviews.length?["등록 또는 제외 처리할 항목 선택 필요"]:[]),
    ...(!confirmed||confirmedRoot!==effectiveRoot?["실제 주거 세대 확인 필요"]:[]),
    ...(!lookedUp?["전유부 조회 필요"]:[])
  ];
  useEffect(()=>{
    // 위치가 이미 있으면 화면 공간을 아끼도록 접고, 초기 위치가 없으면 가져오기 폼을 바로 보여준다.
    if(!locationsLoading)setExpanded(!hasLocations);
  },[locationsLoading,hasLocations]);
  function start(name){if(inFlight.current)return false;inFlight.current=true;setOperation(name);return true;}
  function finish(){inFlight.current=false;setOperation("");}
  function toggleGroup(group,checked){
    const ids=new Set(group.units.map(x=>x.recordId));
    setSelected(old=>checked?[...new Set([...old,...ids])]:old.filter(id=>!ids.has(id)));
    setConfirmed(false);
  }
  function change(key,value){setParcel(p=>({...p,[key]:value}));setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);setNotice("");setError("");}
  async function autoFill(){
    if(!start("hint"))return;
    setError("");setNotice("");setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);
    try{
      const hint=await getBuildingRegisterHint(organizationId,complexId);
      if(!hint?.available){setNotice("공식 지번을 자동 확인할 수 없습니다. 직접 입력해 주세요.");return;}
      const {sigunguCd,bjdongCd,platGbCd,bun,ji,lotAddress}=hint.parcel;
      setParcel({sigunguCd,bjdongCd,platGbCd,bun,ji});
      setNotice("K-apt 지번 후보: "+lotAddress+" · 실제 단지 및 복수 필지 여부를 확인해 주세요.");
    }catch(e){setError(explainError(e));}finally{finish();}
  }
  async function lookup(e){
    e.preventDefault();if(!start("lookup"))return;
    setError("");setNotice("");setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);setPage(0);setExcludedPage(0);setBuildingFilter("");
    try{
      const params={...parcel,bun:parcel.bun.padStart(4,"0"),ji:parcel.ji.padStart(4,"0")};
      const data=await previewBuildingUnits(organizationId,complexId,params);
      setPreview(data);setLookedUp(params);setSelected(data.units.map(x=>x.recordId));
    }catch(e){setError(lookupErrorMessage(e));}finally{finish();}
  }
  async function commit(){
    if(blockers.length||!start("commit"))return;
    setError("");setNotice("");
    try{
      const result=await commitBuildingUnits(organizationId,complexId,Number(effectiveRoot),lookedUp,selected,reviews);
      setResult(result);
      setNotice(`신규 동 ${result.createdBuildings}개 · 단일동 위치 ${result.createdVirtualBuildings}개 · 세대 ${result.createdUnits}개 등록 · 기존 세대 ${result.existingUnits}개 유지 · 공용 위치 ${result.createdCommonAreas??0}개 등록 · 제외 ${result.excludedReviews??0}건`);
      setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);onImported();
    }catch(e){setError(explainError(e));}finally{finish();}
  }
  return <Card className="mb-5 grid gap-3 p-6">
    {hasLocations ? <>
      <h2 className="hidden font-bold md:block">건축물대장 동·호수 가져오기</h2>
      <button type="button" className="flex w-full items-center justify-between gap-3 text-left font-bold md:hidden" aria-expanded={expanded} onClick={()=>setExpanded(value=>!value)}>
        <span>건축물대장 동·호수 가져오기</span>
        <span className="shrink-0 text-sm font-normal text-fixops-muted">{expanded?"접기":"펼치기"} <span className={`ml-1 inline-block transition-transform duration-200 ${expanded?"rotate-180":""}`}>▾</span></span>
      </button>
    </> : <h2 className="font-bold">건축물대장 동·호수 가져오기</h2>}
    <div className={`${hasLocations && !expanded ? "hidden md:grid" : "grid"} gap-3`}>
    <Alert>선택 단지: {complex?.display_name} · {complex?.road_address || "주소 확인 필요"}. 공식 지번을 입력하고 조회 주소와 단지가 일치하는지 확인하세요. 복수 필지는 각각 조회합니다.</Alert>
    <Button type="button" variant="secondary" disabled={busy || !complex?.kapt_code} onClick={autoFill}>K-apt 공식 지번 가져오기</Button>
    {!roots.length && <Alert>먼저 아래 위치 계층에서 COMPLEX 루트 위치를 등록하세요.</Alert>}
    <form className="grid gap-3 sm:grid-cols-3" onSubmit={lookup}>
      {[["sigunguCd","시군구코드",5],["bjdongCd","법정동코드 뒤 5자리",5],["bun","지번 본번",4],["ji","지번 부번",4]].map(([key,label,len])=><Field key={key} label={label} value={parcel[key]} disabled={busy} required inputMode="numeric" maxLength={len} pattern={len===5?"[0-9]{5}":"[0-9]{1,4}"} onChange={e=>change(key,e.target.value.replace(/[^0-9]/g,""))}/>)}
      <Field label="대지 구분" as="select" value={parcel.platGbCd} disabled={busy} onChange={e=>change("platGbCd",e.target.value)}><option value="0">대지</option><option value="1">산</option><option value="2">블록</option></Field>
      <Button type="submit" disabled={busy||locationsLoading||!!locationsError||!roots.length}>공식 전유부 조회</Button>
    </form>
    {busy&&<Alert>{operation==="commit"?"등록 중: 공식 데이터 재조회 및 DB 저장 중입니다.":operation==="hint"?"K-apt 지번 조회 중입니다.":"전유부 데이터를 조회하고 분류 중입니다."}</Alert>}
    {error&&<Alert tone="error">{error}</Alert>}
    {notice&&<Alert tone="success">{notice}</Alert>}
    {preview&&<>
      <p>원본 {preview.sourceCount}건 · 신규 주거 후보 {preview.units.length}건 · 기존 등록 세대 제외 {preview.existingUnitCount || 0}건 · 비주거 후보 {preview.nonResidentialCount}건 · 검토 필요 {preview.reviewCount}건</p>
      <Alert>공식 전유부 후보입니다. 동 정보가 없는 세대는 '단일동'으로 표시합니다. 실제 주거 세대 및 단지 일치 여부를 반드시 확인하세요.</Alert>
      <div className="flex flex-wrap gap-2" role="group" aria-label="전유부 등록 구분">
        {[["auto",`자동 등록 (${preview.units.length})`],["review",`제외·검토 (${preview.excludedCount})`],["summary","반영 예정"]].map(([key,label])=><Button key={key} type="button" variant={tab===key?"primary":"secondary"} disabled={busy} onClick={()=>setTab(key)}>{label}</Button>)}
      </div>
      {tab==="review"&&<div className="grid gap-2 rounded-xl border border-fixops-border p-3">
        <Alert>실제 용도를 확인한 항목만 분류하세요. 비주거 후보는 공용 위치 또는 제외로 처리할 수 있습니다. 제외 결정은 이번 등록에만 적용됩니다.</Alert>
        <div className="max-h-[420px] overflow-y-auto rounded-lg border border-fixops-border" aria-label="제외 및 검토 필요 항목 목록">
          {!preview.excludedUnits?.length&&<p className="p-4 text-sm text-fixops-muted">검토할 항목이 없습니다.</p>}
          {(preview.excludedUnits??[]).slice(excludedPage*50,(excludedPage+1)*50).map(x=><div key={x.recordId} className="grid gap-2 border-b border-fixops-border p-3 last:border-b-0 sm:grid-cols-2">
            <div><strong>{x.buildingName||"단일동"} · {x.unitName||"호명 없음"}</strong><p className="text-sm text-fixops-muted">{x.buildingLabel} — {x.reason}</p></div>
            <Field label="검토 결과" as="select" disabled={busy} value={reviewChoices[x.recordId]||""} onChange={e=>{setReviewChoices(old=>({...old,[x.recordId]:e.target.value}));setConfirmed(false);}}>
              <option value="">검토 보류</option>
              {x.classification==="REVIEW_REQUIRED"&&x.unitName&&<option value="UNIT">주거 세대로 등록</option>}
              <option value="COMMON_AREA">공용 위치로 등록 (단지 루트)</option>
              <option value="EXCLUDE">등록 제외</option>
            </Field>
          </div>)}
        </div>
        <div className="flex items-center gap-3"><Button type="button" variant="secondary" disabled={busy||excludedPage===0} onClick={()=>setExcludedPage(v=>v-1)}>이전</Button><span>{excludedPage+1} 페이지</span><Button type="button" variant="secondary" disabled={busy||(excludedPage+1)*50>=(preview.excludedUnits?.length??0)} onClick={()=>setExcludedPage(v=>v+1)}>다음</Button></div>
      </div>}
      {tab==="summary"&&<div className="grid gap-2 rounded-xl border border-fixops-border p-3 text-sm">
        <p>자동 선택 {selected.length}세대 · 관리자 확인 {reviewUnits}세대 · 공용 위치 {reviewCommon}건</p>
        <p>제외 {reviews.filter(x=>x.action==="EXCLUDE").length}건 · 검토 보류 {preview.excludedCount-reviews.length}건</p>
      </div>}
      {/* 선택한 단지의 활성 루트가 하나면 이미 결정된 범위이므로 중복 선택 UI를 숨긴다. */}
      {roots.length>1&&<Field label="등록할 단지 루트" as="select" value={effectiveRoot} disabled={busy} onChange={e=>{setRoot(e.target.value);setConfirmed(false);}}><option value="">선택</option>{roots.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</Field>}
      {tab==="auto"&&<><div className="flex flex-wrap gap-2"><Button type="button" variant="secondary" disabled={busy} onClick={()=>{setSelected(preview.units.map(u=>u.recordId));setConfirmed(false);}}>전체 후보 선택</Button><Button type="button" variant="secondary" disabled={busy} onClick={()=>{setSelected([]);setConfirmed(false);}}>선택 해제</Button></div>
      <div className="grid gap-3 rounded-xl border border-fixops-border p-3">
        <Field label="위치별 조회" as="select" searchable value={buildingFilter} disabled={busy} onChange={e=>{setBuildingFilter(e.target.value);setPage(0);}}>
          <option value="">전체 위치 ({groups.length}개)</option>
          {groups.map(g=><option key={g.code} value={g.code}>{buildingLabel(g.units[0])} · {g.units.length}세대</option>)}
        </Field>
        <div className="flex max-h-36 flex-wrap gap-2 overflow-auto">
          {groups.map(g=>{
            const count=g.units.filter(x=>selectedSet.has(x.recordId)).length;
            return <div key={g.code} className="flex items-center gap-2 rounded-lg border border-fixops-border px-3 py-2 text-sm">
              <button type="button" disabled={busy} className="font-semibold" onClick={()=>{setBuildingFilter(g.code);setPage(0);}}>{buildingLabel(g.units[0])} ({count}/{g.units.length})</button>
              <button type="button" disabled={busy} className="text-fixops-primary" onClick={()=>toggleGroup(g,count!==g.units.length)}>{count===g.units.length?"해제":"선택"}</button>
            </div>;
          })}
        </div>
        <div className="max-h-[420px] overflow-y-auto rounded-lg border border-fixops-border">
          {visibleUnits.slice(page*50,(page+1)*50).map((unit,i,rows)=><div key={unit.recordId}>
            {(i===0||rows[i-1].buildingNo!==unit.buildingNo)&&<h3 className="sticky top-0 bg-fixops-background px-3 py-2 text-sm font-bold">{buildingLabel(unit)}</h3>}
            <label className="flex gap-3 border-t border-fixops-border px-3 py-2 text-sm">
              <input type="checkbox" disabled={busy} checked={selectedSet.has(unit.recordId)} onChange={e=>{setSelected(v=>e.target.checked?[...new Set([...v,unit.recordId])]:v.filter(x=>x!==unit.recordId));setConfirmed(false);}}/>
              <span><strong>{buildingLabel(unit)} {unit.unitName}</strong><span className="ml-2 text-xs text-fixops-muted">{unit.buildingLabel} · {unit.roadAddress||unit.address}</span></span>
            </label>
          </div>)}
          {!visibleUnits.length&&<p className="p-4 text-sm text-fixops-muted">{emptyCandidateMessage}</p>}
        </div>
        <div className="flex items-center gap-3"><Button variant="secondary" disabled={busy||page===0} onClick={()=>setPage(v=>v-1)}>이전</Button><span>{page+1} / {Math.max(1,Math.ceil(visibleUnits.length/50))} 페이지</span><Button variant="secondary" disabled={busy||(page+1)*50>=visibleUnits.length} onClick={()=>setPage(v=>v+1)}>다음</Button></div>
      </div>
      </>}
      {/* 모바일에서는 스크롤을 따라오지 않게 문서 흐름에 두고, 넓은 화면에서만 하단 고정을 유지한다. */}
      <div className="grid gap-2 rounded-xl border border-fixops-border bg-white p-4 shadow-lg sm:sticky sm:bottom-0 sm:z-10">
        <p className="font-bold">선택 {selected.length+reviewUnits}세대 · 공용 위치 {reviewCommon}건 · {roots.find(x=>String(x.id)===effectiveRoot)?.name||"단지 루트 미선택"}</p>
        <label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={confirmed&&confirmedRoot===effectiveRoot} disabled={busy||!effectiveRoot||(!selected.length&&!reviews.length)} onChange={e=>{setConfirmed(e.target.checked);setConfirmedRoot(effectiveRoot);}}/> 선택한 모든 전유부의 단지 일치 여부와 실제 용도를 확인했습니다.</label>
        {blockers.length>0&&!busy&&<p className="text-sm text-fixops-muted" role="status">등록 조건: {blockers.join(" · ")}</p>}
        {operation==="commit"&&<p role="status" className="text-sm">공식 데이터 재검증 및 저장 중…</p>}
        {error&&<Alert tone="error">{error}</Alert>}
        <Button disabled={busy||blockers.length>0} onClick={commit}>{operation==="commit"?"등록 처리 중…":"선택 항목 반영"}</Button>
      </div>
    </>}
    </div>
    <Modal open={!!result} onClose={()=>setResult(null)} title="세대 등록 완료" description={complex?.display_name} footer={<Button onClick={()=>setResult(null)}>확인</Button>}>
      {result&&<dl className="grid grid-cols-2 gap-3 text-sm"><dt>신규 동</dt><dd>{result.createdBuildings}개</dd><dt>단일동 위치</dt><dd>{result.createdVirtualBuildings}개</dd><dt>신규 세대</dt><dd>{result.createdUnits}세대</dd><dt>공용 위치 등록</dt><dd>{result.createdCommonAreas??0}건</dd><dt>기존 세대 유지</dt><dd>{result.existingUnits}세대</dd></dl>}
      <p className="mt-4 text-sm text-fixops-muted">위치 목록을 갱신합니다. 조회 오류가 있으면 위치 계층에서 새로고침하세요.</p>
    </Modal>
  </Card>;
}
