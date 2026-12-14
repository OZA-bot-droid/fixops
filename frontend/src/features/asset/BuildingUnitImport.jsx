import { useTabMotion } from "../../components/ui/TabTransition";
import ListPager from "../../components/ui/ListPager";
import { useEffect, useMemo, useState, useRef } from "react";
import { Alert, Button, Card, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { previewBuildingUnits, commitBuildingUnits, getBuildingRegisterHint } from "./locationApi";
import { VIRTUAL_NO_DONG_CODE, VIRTUAL_NO_DONG_LABEL } from "./locationRules";

const order=(a,b)=>String(a).localeCompare(String(b),"ko",{numeric:true})||String(a).localeCompare(String(b),"ko");
const buildingLabel=unit=>unit.virtualBuilding?VIRTUAL_NO_DONG_LABEL:(unit.buildingName||unit.buildingNo);
const emptyParcel={sigunguCd:"",bjdongCd:"",platGbCd:"0",bun:"",ji:"0"};
const matchesSearch=(value,query)=>query.trim().toLowerCase().split(/\s+/).filter(Boolean).every(term=>String(value??"").toLowerCase().includes(term));
const duplicateReviewKey=item=>item?.reason?.startsWith("중복 동·호 후보:")
  ? [item.buildingLabel,item.buildingName,item.unitName].join("\u0000")
  : "";
function lookupErrorMessage(error){
  // 외부 조회나 권한 확인이 잠시 실패한 경우, 사용자가 취할 다음 행동을 안내한다.
  if(error?.response?.status===503)return "조회가 잠시 지연되고 있습니다. 잠시 대기 후 다시 시도해 주세요.";
  return explainError(error);
}
export default function BuildingUnitImport({organizationId,complexId,complex,roots,onImported,locationsLoading,locationsError,hasLocations}){
  const [parcel,setParcel]=useState(emptyParcel);
  const [root,setRoot]=useState("");
  const [preview,setPreview]=useState(null);
  const [selected,setSelected]=useState([]);
  const [reviewChoices,setReviewChoices]=useState({});
  const [tab,setTab]=useState("auto");
  const reviewMotion = useTabMotion(tab, tab === "review");
  const summaryMotion = useTabMotion(tab, tab === "summary");
  const autoFormMotion = useTabMotion(tab, tab === "auto");
  const autoListMotion = useTabMotion(tab, tab === "auto");
  const reviews=Object.entries(reviewChoices).filter(([,action])=>action).map(([recordId,action])=>({recordId,action}));
  const reviewUnits=reviews.filter(x=>x.action==="UNIT").length;
  const reviewCommon=reviews.filter(x=>x.action==="COMMON_AREA").length;
  const [confirmed,setConfirmed]=useState(false);
  const [operation,setOperation]=useState("");
  const busy=!!operation;
  const inFlight=useRef(false);
  const [result,setResult]=useState(null);
  const [expanded,setExpanded]=useState(!hasLocations);
  const [mobileViewport,setMobileViewport]=useState(()=>typeof window!=="undefined"&&window.matchMedia("(max-width: 767px)").matches);
  const [buildingFilter,setBuildingFilter]=useState("");
  const [buildingSearchDraft,setBuildingSearchDraft]=useState("");
  const [buildingSearch,setBuildingSearch]=useState("");
  const effectiveRoot=roots.length===1?String(roots[0].id):roots.some(x=>String(x.id)===root)?root:"";
  const [confirmedRoot,setConfirmedRoot]=useState("");
  const groups=useMemo(()=>{
    const byBuilding=new Map();
    for(const unit of preview?.units??[]){
      if(!byBuilding.has(unit.buildingNo))byBuilding.set(unit.buildingNo,[]);
      byBuilding.get(unit.buildingNo).push(unit);
    }
    return [...byBuilding]
      .map(([code,units])=>({code,units:units.sort((a,b)=>order(a.unitNo,b.unitNo)||order(a.recordId,b.recordId))}))
      .sort((a,b)=>a.code===VIRTUAL_NO_DONG_CODE?1:b.code===VIRTUAL_NO_DONG_CODE?-1:order(buildingLabel(a.units[0]),buildingLabel(b.units[0]))||order(a.code,b.code));
  },[preview]);
  const visibleGroups=useMemo(()=>groups.filter(g=>{
    const first=g.units[0];
    const groupText=`${g.code} ${buildingLabel(first)} ${first?.buildingName??""}`;
    const matchesGroup=!buildingSearch||matchesSearch(groupText,buildingSearch);
    const matchesAnyUnit=!buildingSearch||matchesGroup||g.units.some(unit=>matchesSearch(`${groupText} ${unit.unitName} ${unit.unitNo}`,buildingSearch));
    return matchesAnyUnit;
  }),[groups,buildingSearch]);
  const visibleUnits=useMemo(()=>visibleGroups.flatMap(g=>{
    if(buildingFilter&&g.code!==buildingFilter)return [];
    const first=g.units[0];
    const groupText=`${g.code} ${buildingLabel(first)} ${first?.buildingName??""}`;
    return !buildingSearch||matchesSearch(groupText,buildingSearch)
      ? g.units
      : g.units.filter(unit=>matchesSearch(`${groupText} ${unit.unitName} ${unit.unitNo}`,buildingSearch));
  }),[visibleGroups,buildingFilter,buildingSearch]);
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
  useEffect(()=>{
    const media=window.matchMedia("(max-width: 767px)");
    const syncViewport=()=>setMobileViewport(media.matches);
    syncViewport();
    media.addEventListener("change",syncViewport);
    return ()=>media.removeEventListener("change",syncViewport);
  },[]);
  function start(name){if(inFlight.current)return false;inFlight.current=true;setOperation(name);return true;}
  function finish(){inFlight.current=false;setOperation("");}
  function changeParcel(key,value){
    setParcel(current=>({...current,[key]:value}));
    setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);setNotice("");setError("");
  }
  function toggleGroup(group,checked){
    const ids=new Set(group.units.map(x=>x.recordId));
    setSelected(old=>checked?[...new Set([...old,...ids])]:old.filter(id=>!ids.has(id)));
    setConfirmed(false);
  }
  function chooseReview(item,action){
    setReviewChoices(old=>{
      const next={...old,[item.recordId]:action};
      const duplicateKey=duplicateReviewKey(item);
      // 같은 동·호의 중복 공식 후보는 한 건만 위치로 반영하고 나머지는 등록 제외로 고정한다.
      if((action==="UNIT"||action==="COMMON_AREA")&&duplicateKey){
        for(const other of preview?.excludedUnits??[]){
          if(other.recordId!==item.recordId&&duplicateReviewKey(other)===duplicateKey){
            next[other.recordId]="EXCLUDE";
          }
        }
      }else if(action===""&&(old[item.recordId]==="UNIT"||old[item.recordId]==="COMMON_AREA")&&duplicateKey){
        // 위치 등록 선택을 보류로 되돌리면, 그 선택에 따라 자동 제외된 중복 후보도 함께 보류한다.
        for(const other of preview?.excludedUnits??[]){
          if(other.recordId!==item.recordId&&duplicateReviewKey(other)===duplicateKey&&old[other.recordId]==="EXCLUDE"){
            next[other.recordId]="";
          }
        }
      }
      return next;
    });
    setConfirmed(false);
  }
  async function autoFill(){
    if(!start("hint"))return;
    setError("");setNotice("");setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);
    try{
      const hint=await getBuildingRegisterHint(organizationId,complexId);
      if(!hint?.available||!hint.parcel){setNotice("공식 지번을 자동 확인할 수 없습니다. 직접 입력해 주세요.");return;}
      const {sigunguCd,bjdongCd,platGbCd,bun,ji,lotAddress}=hint.parcel;
      setParcel({sigunguCd,bjdongCd,platGbCd,bun,ji});
      setNotice(`K-apt 지번 후보: ${lotAddress} · 실제 단지 및 복수 필지 여부를 확인해 주세요.`);
    }catch(e){setError(explainError(e));}finally{finish();}
  }
  async function lookup(event){
    event.preventDefault();
    if(!start("lookup"))return;
    setError("");setNotice("");setPreview(null);setSelected([]);setReviewChoices({});setTab("auto");setConfirmed(false);setLookedUp(null);setPage(0);setExcludedPage(0);setBuildingFilter("");
    try{
      const params={...parcel,bun:String(parcel.bun).padStart(4,"0"),ji:String(parcel.ji).padStart(4,"0")};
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
  return <Card className={`mb-5 grid p-6 transition-[row-gap] duration-250 ease-in-out motion-reduce:transition-none md:gap-3 ${hasLocations&&!expanded&&mobileViewport?"gap-0":"gap-3"}`}>
    {hasLocations ? <>
      <h2 className="hidden font-bold md:block">건축물대장 동·호수 가져오기</h2>
      <button type="button" className="flex w-full items-center justify-between gap-3 text-left font-bold md:hidden" aria-expanded={expanded} onClick={()=>setExpanded(value=>!value)}>
        <span className="font-bold">건축물대장 동·호수 가져오기</span>
        <span className="flex shrink-0 items-center gap-2 text-sm font-normal text-fixops-muted">
          <span>{expanded?"접기":"펼치기"}</span>
          <svg aria-hidden="true" viewBox="0 0 16 16" fill="none" className={`h-4 w-4 origin-center transition-transform duration-250 ease-in-out motion-reduce:transition-none ${expanded?"rotate-90":""}`}><path d="m6 3 5 5-5 5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" /></svg>
        </span>
      </button>
    </> : <h2 className="font-bold">건축물대장 동·호수 가져오기</h2>}
    {/* 다른 화면과 같은 grid 행 전환을 사용해 모바일 접기/펼치기 애니메이션을 유지한다. */}
    <div className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none md:block md:opacity-100 md:transition-none ${hasLocations&&!expanded?"grid-rows-[0fr] opacity-0":"grid-rows-[1fr] opacity-100"}`} inert={hasLocations&&!expanded&&mobileViewport} aria-hidden={hasLocations&&!expanded&&mobileViewport}>
    <div className="min-h-0 overflow-hidden md:overflow-visible">
    <div className="grid gap-3">
    {!preview&&<Alert>선택 단지: {complex?.display_name} · {complex?.road_address || "주소 확인 필요"}. K-apt 공식 지번을 가져온 뒤, 조회 주소와 단지가 일치하는지 확인하고 전유부를 조회하세요. 복수 필지는 각각 조회합니다.</Alert>}
    <Button type="button" variant="secondary" disabled={busy||!complex?.kapt_code} onClick={autoFill}>K-apt 공식 지번 가져오기</Button>
    {!roots.length && <Alert>먼저 아래 위치 계층에서 COMPLEX 루트 위치를 등록하세요.</Alert>}
    <form className="grid gap-3 lg:grid-cols-6 lg:items-end" onSubmit={lookup}>
      {[['sigunguCd','시군구코드',5],['bjdongCd','법정동코드 뒤 5자리',5],['bun','지번 본번',4],['ji','지번 부번',4]].map(([key,label,length])=><Field key={key} label={label} value={parcel[key]} disabled={busy} required inputMode="numeric" maxLength={length} pattern={length===5?'[0-9]{5}':'[0-9]{1,4}'} onChange={event=>changeParcel(key,event.target.value.replace(/[^0-9]/g,''))}/>)}
      <Field label="대지 구분" as="select" value={parcel.platGbCd} disabled={busy} onChange={event=>changeParcel("platGbCd",event.target.value)}><option value="0">대지</option><option value="1">산</option><option value="2">블록</option></Field>
      <Button type="submit" className="min-w-[154px]" disabled={busy||locationsLoading||!!locationsError||!roots.length}>공식 전유부 조회</Button>
    </form>
    {busy&&<Alert>{operation==="commit"?"등록 중: 공식 데이터 재조회 및 DB 저장 중입니다.":operation==="hint"?"K-apt 공식 지번을 확인하고 있습니다.":"입력한 지번으로 전유부 자료를 조회하고 있습니다."}</Alert>}
    {error&&<Alert tone="error">{error}</Alert>}
    {notice&&<Alert tone="success">{notice}</Alert>}
    {preview&&<>
      <p className="text-xs leading-relaxed text-fixops-muted sm:text-sm">원본 {preview.sourceCount}건 · 신규 주거 후보 {preview.units.length}건 · 기존 등록 세대 제외 {preview.existingUnitCount || 0}건 · 비주거 후보 {preview.nonResidentialCount}건 · 검토 필요 {preview.reviewCount}건</p>
      <Alert>공식 전유부 후보입니다. 동 정보가 없는 세대는 '단일동'으로 표시합니다. 실제 주거 세대 및 단지 일치 여부를 반드시 확인하세요.</Alert>
      <div className="grid grid-cols-3 border-b border-fixops-border sm:hidden" role="tablist" aria-label="전유부 등록 단계">
        {[["auto","자동 등록",preview.units.length],["review","제외·검토",preview.excludedCount],["summary","반영 예정",null]].map(([key,label,count])=><button key={key} type="button" role="tab" aria-selected={tab===key} disabled={busy} onClick={()=>setTab(key)} className={`min-w-0 border-b-2 px-1.5 py-2 text-center text-xs font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none disabled:cursor-not-allowed disabled:opacity-50 ${tab===key?"border-fixops-primary text-fixops-primary":"border-transparent text-fixops-muted hover:text-fixops-text"}`}><span className="block whitespace-nowrap">{label}</span>{count!==null&&<span className="mt-0.5 block text-[11px] font-normal">{count}건</span>}</button>)}
      </div>
      <div className="hidden min-w-0 overflow-x-auto border-b border-fixops-border sm:flex" role="tablist" aria-label="전유부 등록 단계">
        {[["auto",`자동 등록 (${preview.units.length})`],["review",`제외·검토 (${preview.excludedCount})`],["summary","반영 예정"]].map(([key,label])=><button key={key} type="button" role="tab" aria-selected={tab===key} disabled={busy} onClick={()=>setTab(key)} className={`shrink-0 border-b-2 px-4 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none disabled:cursor-not-allowed disabled:opacity-50 ${tab===key?"border-fixops-primary text-fixops-primary":"border-transparent text-fixops-muted hover:text-fixops-text"}`}>{label}</button>)}
      </div>
      {tab==="review"&&<div ref={reviewMotion} className="relative grid gap-2 rounded-xl border border-fixops-border p-3">
        <Alert>실제 용도를 확인한 항목만 분류하세요. 비주거 후보는 공용 위치 또는 제외로 처리할 수 있습니다. 제외 결정은 이번 등록에만 적용됩니다.</Alert>
        <div className="max-h-[240px] overflow-y-auto rounded-lg border border-fixops-border sm:max-h-[420px]" aria-label="제외 및 검토 필요 항목 목록">
          {!preview.excludedUnits?.length&&<p className="p-4 text-sm text-fixops-muted">검토할 항목이 없습니다.</p>}
          {(preview.excludedUnits??[]).slice(excludedPage*50,(excludedPage+1)*50).map(x=><div key={x.recordId} className="flex flex-col gap-2 border-t border-fixops-border px-3 py-2 text-sm sm:flex-row sm:items-center sm:justify-between sm:gap-4">
            <div className="min-w-0 flex-1">
              <strong>{x.buildingName||"단일동"} {x.unitName||"호명 없음"}</strong>
              <span className="ml-2 text-xs text-fixops-muted">{x.buildingLabel}</span>
              <p className="mt-1 text-xs text-fixops-muted">{x.reason}</p>
            </div>
            <div className="grid grid-cols-2 gap-x-3 gap-y-1 sm:w-72" role="radiogroup" aria-label={`${x.buildingName||"단일동"} ${x.unitName||"호명 없음"} 처리 방법`}>
              {[["","검토 보류"],...(x.classification==="REVIEW_REQUIRED"&&x.unitName?[["UNIT","주거 세대로 등록"]]:[]),["COMMON_AREA","공용 위치 등록"],["EXCLUDE","등록 제외"]].map(([action,label])=><label key={action||"HOLD"} className="flex cursor-pointer items-center gap-1.5 text-xs text-fixops-text">
                <input type="radio" name={`review-${x.recordId}`} value={action} disabled={busy} checked={(reviewChoices[x.recordId]||"")===action} onChange={()=>chooseReview(x,action)}/>
                <span>{label}</span>
              </label>)}
            </div>
          </div>)}
        </div>
        <ListPager mode="offset" page={excludedPage} size={50} total={preview.excludedUnits?.length??0} busy={busy} onPage={setExcludedPage}/>
      </div>}
      {tab==="summary"&&<section ref={summaryMotion} className="relative grid gap-3 rounded-xl border border-fixops-border p-4 text-sm" aria-label="반영 예정 요약">
        <div>
          <h3 className="font-bold">이번 조회에서 처리할 항목</h3>
          <p className="mt-1 text-xs text-fixops-muted">검토 보류 항목은 이번 등록에 포함되지 않습니다.</p>
        </div>
        <div className="grid gap-2 sm:grid-cols-2">
          {[
            ["자동 등록 세대",selected.length,"자동 등록 목록에서 선택한 세대"],
            ["주거 세대로 등록",reviewUnits,"제외·검토 목록에서 주거 세대로 지정한 항목"],
            ["공용 위치로 등록",reviewCommon,"단지 루트 아래에 추가할 공용 위치"],
            ["등록 제외",reviews.filter(x=>x.action==="EXCLUDE").length,"이번 등록에서 제외하기로 한 항목"],
            ["검토 보류",Math.max(0,preview.excludedCount-reviews.length),"아직 처리 방법을 정하지 않은 항목"]
          ].map(([label,count,description])=><div key={label} className="flex items-center justify-between gap-3 rounded-lg border border-fixops-border bg-white px-3 py-2.5">
            <div className="min-w-0"><p className="font-semibold">{label}</p><p className="mt-0.5 text-xs text-fixops-muted">{description}</p></div>
            <strong className="shrink-0 text-base">{count}{label.includes("세대")?"세대":"건"}</strong>
          </div>)}
        </div>
      </section>}
      {/* 선택한 단지의 활성 루트가 하나면 이미 결정된 범위이므로 중복 선택 UI를 숨긴다. */}
      {roots.length>1&&<Field label="등록할 단지 루트" as="select" value={effectiveRoot} disabled={busy} onChange={e=>{setRoot(e.target.value);setConfirmed(false);}}><option value="">선택</option>{roots.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</Field>}
      {tab==="auto"&&<>
      <form ref={autoFormMotion} className="relative grid grid-cols-[1fr_auto] items-end gap-2" onSubmit={e=>{e.preventDefault();setBuildingSearch(buildingSearchDraft.trim());setBuildingFilter("");setPage(0);}}>
        <Field label="위치 검색" value={buildingSearchDraft} disabled={busy} placeholder="동 이름, 호수 또는 코드" onChange={e=>setBuildingSearchDraft(e.target.value)}/>
        <Button type="submit" disabled={busy}>검색</Button>
      </form>
      <div ref={autoListMotion} className="relative grid gap-3 rounded-xl border border-fixops-border p-3">
        <p className="text-sm font-semibold">위치 선택</p>
        <label className="flex cursor-pointer items-center gap-2 rounded-lg bg-fixops-background px-3 py-2 text-sm font-medium">
          <input type="checkbox" disabled={busy||!preview.units.length} checked={selected.length===preview.units.length&&preview.units.length>0} ref={node=>{if(node)node.indeterminate=selected.length>0&&selected.length<preview.units.length;}} onChange={e=>{setSelected(e.target.checked?preview.units.map(u=>u.recordId):[]);setConfirmed(false);}}/>
          <span>전체 후보 선택</span>
          <span className="ml-auto text-xs text-fixops-muted">{selected.length} / {preview.units.length}세대 선택</span>
        </label>
        <div className="grid max-h-[30vh] grid-cols-2 gap-1 overflow-y-auto sm:max-h-36 sm:flex sm:flex-wrap sm:gap-2">
          {visibleGroups.map(g=>{
            const count=g.units.filter(x=>selectedSet.has(x.recordId)).length;
            return <div key={g.code} className={`flex min-w-0 items-center gap-1 rounded-lg border px-2 py-1 text-xs sm:gap-2 sm:px-3 sm:py-2 sm:text-sm ${buildingFilter===g.code?"border-fixops-primary bg-blue-50":"border-fixops-border bg-white"}`}>
              <input type="checkbox" disabled={busy} aria-label={`${buildingLabel(g.units[0])} 전체 세대 선택`} checked={count===g.units.length&&g.units.length>0} ref={node=>{if(node)node.indeterminate=count>0&&count<g.units.length;}} onChange={e=>toggleGroup(g,e.target.checked)}/>
              <button type="button" disabled={busy} className="flex min-w-0 flex-1 items-center gap-1 text-left" aria-pressed={buildingFilter===g.code} onClick={()=>{setBuildingFilter(current=>current===g.code?"":g.code);setPage(0);}}>
                <span className="min-w-0 truncate font-semibold">{buildingLabel(g.units[0])}</span>
                <span className="shrink-0 text-[10px] text-fixops-muted sm:text-xs">{count}/{g.units.length}</span>
              </button>
            </div>;
          })}
        </div>
        <div className="max-h-[240px] overflow-y-auto rounded-lg border border-fixops-border sm:max-h-[420px]">
          {visibleUnits.slice(page*50,(page+1)*50).map((unit,i,rows)=><div key={unit.recordId}>
            {(i===0||rows[i-1].buildingNo!==unit.buildingNo)&&<h3 className="sticky top-0 bg-fixops-background px-3 py-2 text-sm font-bold">{buildingLabel(unit)}</h3>}
            <label className="flex gap-3 border-t border-fixops-border px-3 py-2 text-sm">
              <input type="checkbox" disabled={busy} checked={selectedSet.has(unit.recordId)} onChange={e=>{setSelected(v=>e.target.checked?[...new Set([...v,unit.recordId])]:v.filter(x=>x!==unit.recordId));setConfirmed(false);}}/>
              <span><strong>{buildingLabel(unit)} {unit.unitName}</strong><span className="ml-2 text-xs text-fixops-muted">{unit.buildingLabel} · {unit.roadAddress||unit.address}</span></span>
            </label>
          </div>)}
          {!visibleUnits.length&&<p className="p-4 text-sm text-fixops-muted">{visibleGroups.length?emptyCandidateMessage:"검색 조건에 맞는 위치가 없습니다."}</p>}
        </div>
        <ListPager mode="offset" page={page} size={50} total={visibleUnits.length} busy={busy} onPage={setPage}/>
      </div>
      </>}
      {/* 반영 확인 영역은 화면을 따라다니지 않고 가져오기 카드 안의 문서 흐름에 둔다. */}
      <div className="grid w-full min-w-0 gap-2 rounded-xl border border-fixops-border bg-white p-4 shadow-lg">
        <p className="font-bold">선택 {selected.length+reviewUnits}세대 · 공용 위치 {reviewCommon}건 · {roots.find(x=>String(x.id)===effectiveRoot)?.name||"단지 루트 미선택"}</p>
        <label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={confirmed&&confirmedRoot===effectiveRoot} disabled={busy||!effectiveRoot||(!selected.length&&!reviews.length)} onChange={e=>{setConfirmed(e.target.checked);setConfirmedRoot(effectiveRoot);}}/> 선택한 모든 전유부의 단지 일치 여부와 실제 용도를 확인했습니다.</label>
        {blockers.length>0&&!busy&&<p className="text-sm text-fixops-muted" role="status">등록 조건: {blockers.join(" · ")}</p>}
        {operation==="commit"&&<p role="status" className="text-sm">공식 데이터 재검증 및 저장 중…</p>}
        {error&&<Alert tone="error">{error}</Alert>}
        <Button disabled={busy||blockers.length>0} onClick={commit}>{operation==="commit"?"등록 처리 중…":"선택 항목 반영"}</Button>
      </div>
    </>}
    </div>
    </div>
    </div>
    <Modal open={!!result} onClose={()=>setResult(null)} title="세대 등록 완료" description={complex?.display_name} footer={<Button onClick={()=>setResult(null)}>확인</Button>}>
      {result&&<dl className="grid grid-cols-2 gap-3 text-sm"><dt>신규 동</dt><dd>{result.createdBuildings}개</dd><dt>단일동 위치</dt><dd>{result.createdVirtualBuildings}개</dd><dt>신규 세대</dt><dd>{result.createdUnits}세대</dd><dt>공용 위치 등록</dt><dd>{result.createdCommonAreas??0}건</dd><dt>기존 세대 유지</dt><dd>{result.existingUnits}세대</dd></dl>}
      <p className="mt-4 text-sm text-fixops-muted">위치 목록을 갱신합니다. 조회 오류가 있으면 위치 계층에서 새로고침하세요.</p>
    </Modal>
  </Card>;
}
