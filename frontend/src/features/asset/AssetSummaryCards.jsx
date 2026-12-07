import { useState } from "react";
import { Card } from "../../components/ui";

// 이미 조회된 위치·설비 목록에서 화면에 보여줄 전체/활성/비활성 개수를 계산한다.
function SummaryCard({ label, value, detail }) {
  return <Card className="grid gap-2 p-5"><p className="text-sm font-medium text-fixops-muted">{label}</p><p className="text-3xl font-bold text-fixops-text">{value}</p><p className="text-xs text-fixops-muted">{detail}</p></Card>;
}

export default function AssetSummaryCards({ locations, locationsLoading, locationsError, assets, assetsLoading, assetsError }) {
  const [mobileExpanded, setMobileExpanded] = useState(false);
  // 조회 중이거나 실패한 경우 실제 개수처럼 오해하지 않도록 대시로 표시한다.
  const locationCount = locationsLoading || locationsError ? "—" : locations.length;
  const activeLocationCount = locationsLoading || locationsError ? "—" : locations.filter(item => item.status === "ACTIVE").length;
  const assetCount = assetsLoading || assetsError ? "—" : assets.length;
  const activeAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "ACTIVE").length;
  const inactiveAssetCount = assetsLoading || assetsError ? "—" : assets.filter(item => item.status === "INACTIVE").length;

  const cards = <div className="grid grid-cols-2 gap-3 sm:grid-cols-2 sm:gap-4 xl:grid-cols-5">
    <SummaryCard label="전체 위치" value={locationCount} detail="위치 계층에 등록된 위치" />
    <SummaryCard label="활성 위치" value={activeLocationCount} detail="현재 사용할 수 있는 위치" />
    <SummaryCard label="전체 설비" value={assetCount} detail="현재 조직 범위의 설비" />
    <SummaryCard label="활성 설비" value={activeAssetCount} detail="현재 사용 중인 설비" />
    <SummaryCard label="비활성 설비" value={inactiveAssetCount} detail="현재 사용 중지된 설비" />
  </div>;

  return <>
    {/* 모바일에서는 요약 카드를 접어 목록까지 내려가는 스크롤을 줄이고, 넓은 화면에서는 항상 표시한다. */}
    <button type="button" aria-expanded={mobileExpanded} onClick={() => setMobileExpanded(value => !value)}
      className="flex w-full items-center justify-between rounded-xl border border-fixops-border bg-white px-4 py-3 text-left sm:hidden">
      <span><span className="block text-sm font-semibold">위치·설비 요약</span><span className="mt-1 block text-xs text-fixops-muted">위치 {locationCount}개 · 설비 {assetCount}개</span></span>
      <span aria-hidden="true" className="ml-3 text-fixops-muted">{mobileExpanded ? "접기 ▴" : "펼치기 ▾"}</span>
    </button>
    <div className={`${mobileExpanded ? "block" : "hidden"} sm:block`}>{cards}</div>
  </>;
}
