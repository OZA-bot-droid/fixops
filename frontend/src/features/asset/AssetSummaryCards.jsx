import { useState } from "react";
import { Card } from "../../components/ui";

// 전체 수를 중심에 두고 활성·비활성 수는 색상 패널로 구분한다.
function SummaryCard({ label, description, total, active, inactive, tone }) {
  const tones = tone === "location"
    ? { badge: "bg-blue-50 text-blue-700" }
    : { badge: "bg-violet-50 text-violet-700" };

  return <Card className="overflow-hidden p-0 shadow-sm">
    <div className="grid gap-4 p-5">
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="text-sm font-bold text-fixops-text">{label}</p>
          <p className="mt-1 text-xs text-fixops-muted">{description}</p>
        </div>
        <span className={`shrink-0 rounded-full px-2.5 py-1 text-[11px] font-semibold ${tones.badge}`}>
          {tone === "location" ? "LOCATION" : "ASSET"}
        </span>
      </div>
      <div className="flex items-baseline gap-2 border-b border-fixops-border pb-4">
        <span className="text-4xl font-bold tracking-tight text-fixops-text">{total}</span>
        <span className="text-sm text-fixops-muted">개 전체</span>
      </div>
      <div className="grid grid-cols-2 gap-2">
        <div className="flex items-center justify-between gap-2 rounded-xl bg-emerald-50 px-3 py-2.5">
          <span className="flex items-center gap-2 text-xs font-medium text-emerald-800">
            <span aria-hidden="true" className="h-2 w-2 rounded-full bg-emerald-500" />활성
          </span>
          <span className="text-lg font-bold text-emerald-900">{active}</span>
        </div>
        <div className="flex items-center justify-between gap-2 rounded-xl bg-slate-100 px-3 py-2.5">
          <span className="flex items-center gap-2 text-xs font-medium text-slate-600">
            <span aria-hidden="true" className="h-2 w-2 rounded-full bg-slate-400" />비활성
          </span>
          <span className="text-lg font-bold text-slate-700">{inactive}</span>
        </div>
      </div>
    </div>
  </Card>;
}

export default function AssetSummaryCards({ locations, locationsLoading, locationsError, assets, assetsLoading, assetsError }) {
  const [summaryExpanded, setSummaryExpanded] = useState(false);
  // 조회 중이거나 실패한 경우 실제 개수처럼 오해하지 않도록 대시로 표시한다.
  const locationCount = locationsLoading || locationsError ? "—" : locations.length;
  const activeLocationCount = locationsLoading || locationsError ? "—" : locations.filter(item => item.status === "ACTIVE").length;
  const inactiveLocationCount = locationsLoading || locationsError ? "—" : locations.filter(item => item.status === "INACTIVE").length;
  const assetCount = assetsLoading || assetsError ? "—" : assets.length;
  const activeAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "ACTIVE").length;
  const inactiveAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "INACTIVE").length;

  const cards = <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 sm:gap-4">
    <SummaryCard label="위치" description="위치 계층에 등록된 위치" total={locationCount}
      active={activeLocationCount} inactive={inactiveLocationCount} tone="location" />
    <SummaryCard label="설비" description="현재 조직 범위의 설비" total={assetCount}
      active={activeAssetCount} inactive={inactiveAssetCount} tone="asset" />
  </div>;

  return <>
    {/* 모바일에서만 요약 카드 접기·펼치기를 제공하고 PC에서는 항상 표시한다. */}
    <button type="button" aria-expanded={summaryExpanded} onClick={() => setSummaryExpanded(value => !value)}
      className="flex w-full items-center justify-between rounded-xl border border-fixops-border bg-white px-4 py-3 text-left md:hidden">
      <span><span className="block text-sm font-semibold">위치·설비 요약</span><span className="mt-1 block text-xs text-fixops-muted">위치 {locationCount}개 · 설비 {assetCount}개</span></span>
      <span className="ml-3 flex shrink-0 items-center gap-2 text-fixops-muted">
        <span>{summaryExpanded ? "접기" : "펼치기"}</span>
        <svg aria-hidden="true" viewBox="0 0 16 16" fill="none" className={`h-4 w-4 shrink-0 origin-center transition-transform duration-250 ease-in-out motion-reduce:transition-none ${summaryExpanded ? "rotate-90" : "rotate-180"}`}><path d="m6 3 5 5-5 5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" /></svg>
      </span>
    </button>
    {/* grid 행 높이를 전환해 요약 카드가 펼쳐지고 접히는 움직임을 만든다. */}
    <div className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none md:block md:opacity-100 md:transition-none ${summaryExpanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}>
      <div className="min-h-0 overflow-hidden md:overflow-visible">
        <div className="pt-3 md:pt-0">{cards}</div>
      </div>
    </div>
  </>;
}
