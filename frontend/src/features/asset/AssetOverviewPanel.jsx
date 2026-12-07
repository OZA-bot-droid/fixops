import { useEffect, useMemo, useState } from "react";
import { Alert, Button, Card, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { listAssets } from "./assetApi";
import { locationPathMap } from "./locationRules";
import AssetSummaryCards from "./AssetSummaryCards";
import AssetSearchFilter from "./AssetSearchFilter";
import AssetWorkHistory from "./AssetWorkHistory";

// 선택한 업무 범위의 자산 요약, 검색과 최근 작업 이력을 구성한다.
export default function AssetOverviewPanel({ organizationId, complexId, locations, locationsLoading, locationsError, onRefreshLocations, onOpenAssetHistory, role }) {
  const [assets, setAssets] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const [keyword, setKeyword] = useState("");
  const [keywordDraft, setKeywordDraft] = useState("");
  const [category, setCategory] = useState("");
  const [status, setStatus] = useState("");
  const [selectedId, setSelectedId] = useState(null);
  const [page, setPage] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError("");
    listAssets(organizationId, complexId, controller.signal).then(data => {
      if (!controller.signal.aborted) {
        setAssets(data);
        setSelectedId(current => data.some(asset => String(asset.id) === String(current)) ? current : data[0]?.id ?? null);
      }
    }).catch(e => {
      if (!controller.signal.aborted) { setAssets([]); setSelectedId(null); setError(explainError(e)); }
    }).finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [organizationId, complexId, revision]);

  const locationPaths = useMemo(() => locationPathMap(locations), [locations]);
  const categories = useMemo(() => [...new Set(assets.map(asset => asset.categoryName || "미분류"))].sort((a, b) => a.localeCompare(b, "ko")), [assets]);
  // 검색은 설비명·코드·카테고리·위치 경로에 적용하고, 상태/카테고리 선택도 함께 반영한다.
  const filteredAssets = useMemo(() => {
    const query = keyword.trim().toLocaleLowerCase("ko-KR");
    return assets.filter(asset => {
      const location = locationPaths.get(String(asset.locationId)) || "";
      const matches = !query || [asset.name, asset.assetCode, asset.categoryName, location].some(value => String(value || "").toLocaleLowerCase("ko-KR").includes(query));
      return matches && (!category || (asset.categoryName || "미분류") === category) && (!status || asset.status === status);
    });
  }, [assets, category, keyword, locationPaths, status]);
  const selectedAsset = assets.find(asset => String(asset.id) === String(selectedId));
  // 설비 수가 많아져도 한 화면에는 5개만 그려 목록을 짧게 유지한다.
  const pageSize = 5;
  const pageCount = Math.max(1, Math.ceil(filteredAssets.length / pageSize));
  const currentPage = Math.min(page, pageCount - 1);
  const visibleAssets = filteredAssets.slice(currentPage * pageSize, (currentPage + 1) * pageSize);

  useEffect(() => { setPage(0); }, [keyword, category, status]);

  function refresh() { onRefreshLocations?.(); setRevision(value => value + 1); }
  function clearFilters() { setKeyword(""); setKeywordDraft(""); setCategory(""); setStatus(""); }
  function applySearch() { setKeyword(keywordDraft); }
  const locationName = asset => locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`;

  return <div className="grid gap-5">
    <div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-lg font-bold">자산 관리 요약</h2><p className="mt-1 text-sm text-fixops-muted">설비를 찾아 정보를 확인하고 최근 작업 이력을 살펴봅니다.</p></div><Button variant="secondary" disabled={loading || locationsLoading} onClick={refresh}>새로고침</Button></div>
    {locationsError && <Alert tone="error">위치 현황을 불러오지 못했습니다. {locationsError}</Alert>}
    {error && <Alert tone="error">설비 목록을 불러오지 못했습니다. {error}</Alert>}
    <AssetSummaryCards locations={locations} locationsLoading={locationsLoading} locationsError={locationsError} assets={assets} assetsLoading={loading} assetsError={error} />
    <AssetSearchFilter categories={categories} keyword={keywordDraft} onKeywordChange={setKeywordDraft} onSearch={applySearch} category={category} onCategoryChange={setCategory} status={status} onStatusChange={setStatus} resultCount={filteredAssets.length} loading={loading || !!error} hasFilters={!!(keyword || keywordDraft || category || status)} onClear={clearFilters} />
    {loading ? <p role="status" className="py-8 text-center text-sm text-fixops-muted">설비 목록 조회 중…</p> : !error && filteredAssets.length === 0 ? <p className="py-8 text-center text-sm text-fixops-muted">조건에 맞는 설비가 없습니다.</p> : !error && <Card className="overflow-hidden">
      <>
        <div className="hidden overflow-x-auto sm:block"><table className="w-full min-w-[680px] table-fixed text-left text-sm"><colgroup><col className="w-[22%]" /><col className="w-[20%]" /><col className="w-[18%]" /><col className="w-[26%]" /><col className="w-[14%]" /></colgroup><thead className="bg-fixops-background text-xs text-fixops-muted"><tr>{["설비명", "설비코드", "카테고리", "설치 위치", "상태"].map(name => <th key={name} scope="col" className={`px-4 py-3 font-semibold ${name === "상태" ? "text-center" : ""}`}>{name}</th>)}</tr></thead><tbody>{visibleAssets.map(asset => <tr key={asset.id} className={`cursor-pointer border-t border-fixops-border align-middle hover:bg-fixops-background ${String(selectedId) === String(asset.id) ? "bg-blue-50" : ""}`} onClick={() => setSelectedId(asset.id)}><td className="break-words px-4 py-3 font-semibold">{asset.name}</td><td className="break-all px-4 py-3">{asset.assetCode || "—"}</td><td className="break-words px-4 py-3">{asset.categoryName || "미분류"}</td><td className="break-words px-4 py-3">{locationName(asset)}</td><td className="whitespace-nowrap px-4 py-3 text-center"><StatusBadge status={asset.status} /></td></tr>)}</tbody></table></div>
        {/* 모바일은 카드 형태를 기본 사용하므로 보기 전환 버튼 없이 가로 스크롤을 피한다. */}
        <div className="grid gap-3 p-3 sm:hidden">{visibleAssets.map(asset => <button key={asset.id} type="button" onClick={() => setSelectedId(asset.id)} className={`grid gap-3 rounded-xl border p-4 text-left ${String(selectedId) === String(asset.id) ? "border-fixops-primary bg-blue-50" : "border-fixops-border"}`}><div className="flex items-start justify-between gap-3"><span className="break-words font-bold">{asset.name}</span><StatusBadge status={asset.status} /></div><dl className="grid grid-cols-[76px_1fr] gap-2 text-sm"><dt className="text-fixops-muted">카테고리</dt><dd className="break-words">{asset.categoryName || "미분류"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd className="break-words">{locationName(asset)}</dd><dt className="text-fixops-muted">설비코드</dt><dd className="break-all">{asset.assetCode || "—"}</dd></dl></button>)}</div>
      </>
      {filteredAssets.length > pageSize && <div className="flex items-center justify-between border-t border-fixops-border px-4 py-3 text-sm"><span className="text-fixops-muted">{currentPage + 1} / {pageCount}페이지 · 총 {filteredAssets.length}개</span><div className="flex gap-2"><Button variant="secondary" className="min-h-9 px-3" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>이전</Button><Button variant="secondary" className="min-h-9 px-3" disabled={currentPage + 1 >= pageCount} onClick={() => setPage(currentPage + 1)}>다음</Button></div></div>}
    </Card>}
    {selectedAsset && <div className="grid gap-5 xl:grid-cols-[minmax(0,0.8fr)_minmax(0,1.2fr)]"><Card className="grid content-start gap-4 p-5"><div><p className="text-xs font-semibold text-fixops-muted">선택 설비</p><h3 className="mt-1 text-lg font-bold">{selectedAsset.name}</h3></div><dl className="grid grid-cols-[96px_1fr] gap-3 text-sm"><dt className="text-fixops-muted">설비코드</dt><dd className="break-all font-medium">{selectedAsset.assetCode || "—"}</dd><dt className="text-fixops-muted">카테고리</dt><dd>{selectedAsset.categoryName || "미분류"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd>{locationName(selectedAsset)}</dd><dt className="text-fixops-muted">상태</dt><dd><StatusBadge status={selectedAsset.status} /></dd><dt className="text-fixops-muted">설명</dt><dd className="whitespace-pre-wrap">{selectedAsset.description || "등록된 설명이 없습니다."}</dd></dl></Card>
      <Card className="grid content-start gap-4 p-5"><div className="flex flex-wrap items-start justify-between gap-3"><div><h3 className="font-bold">최근 작업 이력</h3><p className="mt-1 text-sm text-fixops-muted">최신 작업 이력 최대 3건을 표시합니다.</p></div>{(role === "ADMIN" || role === "TECHNICIAN") && <Button variant="secondary" className="min-h-9 whitespace-nowrap px-3" onClick={() => onOpenAssetHistory?.(selectedAsset.id)}>전체 이력 보기</Button>}</div><AssetWorkHistory key={selectedAsset.id} organizationId={organizationId} complexId={complexId} assetId={selectedAsset.id} role={role} compact /></Card>
    </div>}
  </div>;
}
