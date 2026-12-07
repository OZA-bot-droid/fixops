import { useState } from "react";
import { Card } from "../../components/ui";

// 이미 조회된 위치·설비 목록에서 화면에 보여줄 전체/활성/비활성 개수를 계산한다.
function SummaryCard({ label, value, detail }) {
  return <Card className="grid gap-2 p-5"><p className="text-sm font-medium text-fixops-muted">{label}</p><p className="text-3xl font-bold text-fixops-text">{value}</p><p className="text-xs text-fixops-muted">{detail}</p></Card>;
}

export default function AssetSummaryCards({ locations, locationsLoading, locationsError, assets, assetsLoading, assetsError }) {
  const [summaryExpanded, setSummaryExpanded] = useState(false);
  // 조회 중이거나 실패한 경우 실제 개수처럼 오해하지 않도록 대시로 표시한다.
  const locationCount = locationsLoading || locationsError ? "—" : locations.length;
  const activeLocationCount = locationsLoading || locationsError ? "—" : locations.filter(item => item.status === "ACTIVE").length;
  const assetCount = assetsLoading || assetsError ? "—" : assets.length;
  const activeAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "ACTIVE").length;
  const inactiveAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "INACTIVE").length;

  const cards = <div className="grid grid-cols-2 gap-3 sm:gap-4 2xl:grid-cols-5">
    <SummaryCard label="전체 위치" value={locationCount} detail="위치 계층에 등록된 위치" />
    <SummaryCard label="활성 위치" value={activeLocationCount} detail="현재 사용할 수 있는 위치" />
    <SummaryCard label="전체 설비" value={assetCount} detail="현재 조직 범위의 설비" />
    <SummaryCard label="활성 설비" value={activeAssetCount} detail="현재 사용 중인 설비" />
    <SummaryCard label="비활성 설비" value={inactiveAssetCount} detail="현재 사용 중지된 설비" />
  </div>;

  return <>
    {/* 화면이 좁을 때 요약 카드가 목록 공간을 차지하지 않도록 모든 화면에서 접고 펼칠 수 있다. */}
    <button type="button" aria-expanded={summaryExpanded} onClick={() => setSummaryExpanded(value => !value)}
      className="flex w-full items-center justify-between rounded-xl border border-fixops-border bg-white px-4 py-3 text-left">
      <span><span className="block text-sm font-semibold">위치·설비 요약</span><span className="mt-1 block text-xs text-fixops-muted">위치 {locationCount}개 · 설비 {assetCount}개</span></span>
      <span className="ml-3 flex shrink-0 items-center gap-2 text-fixops-muted">
        <span>{summaryExpanded ? "접기" : "펼치기"}</span>
        <svg aria-hidden="true" viewBox="0 0 16 16" fill="none" className={`h-4 w-4 shrink-0 origin-center transition-transform duration-250 ease-in-out motion-reduce:transition-none ${summaryExpanded ? "rotate-90" : "rotate-180"}`}><path d="m6 3 5 5-5 5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" /></svg>
      </span>
    </button>
    {/* grid 행 높이를 전환해 요약 카드가 펼쳐지고 접히는 움직임을 만든다. */}
    <div className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none ${summaryExpanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}>
      <div className="min-h-0 overflow-hidden">
        <div className="pt-3">{cards}</div>
      </div>
    </div>
  </>;
}
