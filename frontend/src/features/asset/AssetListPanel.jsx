import { useToast } from "../../components/ui/ToastProvider";
import { useEffect, useMemo, useState } from "react";
import { Alert, Button, Card, Field, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { createAssets, listAssets, updateAsset } from "./assetApi";
import { locationPathMap } from "./locationRules";
import AssetFormModal from "./AssetFormModal";
import AssetDetailModal from "./AssetDetailModal";

export default function AssetListPanel({ organizationId, complexId, kind, complex, locations, locationsLoading, locationsError, writable, role, openAssetId = null, onAssetDetailOpened }) {
  const [assets, setAssets] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const { notify } = useToast();
  const [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null);
  const [selectedAsset, setSelectedAsset] = useState(null);
  const [keyword, setKeyword] = useState("");
  const [keywordDraft, setKeywordDraft] = useState("");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [page, setPage] = useState(0);
  const locationPaths = useMemo(() => locationPathMap(locations), [locations]);
  const filteredAssets = useMemo(() => {
    const query = keyword.trim().toLocaleLowerCase("ko-KR");
    return assets.filter(asset => {
      const matchesSearch = !query || [asset.name, asset.assetCode, asset.categoryName,
        locationPaths.get(String(asset.locationId))].some(value => String(value || "").toLocaleLowerCase("ko-KR").includes(query));
      const matchesStatus = statusFilter === "ALL" || asset.status === statusFilter;
      return matchesSearch && matchesStatus;
    });
  }, [assets, keyword, locationPaths, statusFilter]);
  const pageSize = 5;
  const pageCount = Math.max(1, Math.ceil(filteredAssets.length / pageSize));
  const currentPage = Math.min(page, pageCount - 1);
  const visibleAssets = filteredAssets.slice(currentPage * pageSize, (currentPage + 1) * pageSize);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError("");
    listAssets(organizationId, complexId, controller.signal)
      .then(data => { if (!controller.signal.aborted) setAssets(data); })
      .catch(e => { if (!controller.signal.aborted) { setAssets([]); setError(explainError(e)); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [organizationId, complexId, revision]);

  useEffect(() => {
    if (loading || openAssetId == null) return;
    const requestedAsset = assets.find(asset => String(asset.id) === String(openAssetId));
    if (requestedAsset) setSelectedAsset(requestedAsset);
    onAssetDetailOpened?.();
  }, [assets, loading, onAssetDetailOpened, openAssetId]);

  async function save(values) {
    if (!writable || !form) throw new Error("ACCESS_DENIED");
    if (form.asset) {
      await updateAsset(organizationId, complexId, form.asset.id, values);
      notify("설비 정보를 수정했습니다.", { tone: "success" });
    } else {
      const created = await createAssets(organizationId, complexId, values);
      notify(`${created.length}개 설비를 등록했습니다.`, { tone: "success" });
    }
    setRevision(value => value + 1);
  }

  const hasActiveLocation = locations.some(location => location.status === "ACTIVE");

  return <>
    {locationsError && writable && <div className="mb-4"><Alert tone="error">위치 정보를 조회하지 못해 설비를 등록할 수 없습니다. {locationsError}</Alert></div>}
    {!locationsLoading && !locationsError && !hasActiveLocation && writable && <div className="mb-4"><Alert>설비 등록 전에 활성 위치를 먼저 등록해 주세요.</Alert></div>}
    <Card className="grid content-start gap-4 p-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between"><div className="min-w-0"><h2 className="font-bold">설비 목록</h2>{!loading && !error && <p className="mt-1 text-sm text-fixops-muted">{keyword.trim() || statusFilter !== "ALL" ? `조건 결과 ${filteredAssets.length}개 · 전체 ${assets.length}개` : `총 ${assets.length}개`} · 설비를 선택하면 상세 정보와 전체 작업 이력을 확인할 수 있습니다.</p>}</div>
        <div className={`flex gap-2 ${writable?"flex-row-reverse":"flex-row"} sm:flex-row`}><Button variant="secondary" disabled={loading} onClick={() => { setRevision(value => value + 1); }}>새로고침</Button>{writable && <Button className="flex-1 sm:flex-none" disabled={locationsLoading || !!locationsError || !hasActiveLocation} onClick={() => { setForm({ asset: null }); }}>설비 등록</Button>}</div>
      </div>
      {assets.length > 0 && <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
        <form className="flex min-w-0 flex-1 flex-col gap-2 sm:flex-row sm:items-end" onSubmit={event => { event.preventDefault(); setKeyword(keywordDraft); setPage(0); }}>
          <div className="min-w-0 flex-1"><Field label="설비 검색" placeholder="설비명, 코드, 카테고리, 설치 위치" value={keywordDraft} onChange={event => setKeywordDraft(event.target.value)} /></div>
          <Button type="submit" disabled={loading}>검색</Button>
          {(keyword || keywordDraft) && <Button type="button" variant="secondary" onClick={() => { setKeyword(""); setKeywordDraft(""); setPage(0); }}>검색 지우기</Button>}
        </form>
        <div role="group" aria-label="설비 상태 필터" className="flex shrink-0 justify-end pr-2">
          <div className="inline-flex flex-wrap gap-1 rounded-xl border border-fixops-border bg-white p-1">
            {[{ value: "ALL", label: "전체", count: assets.length }, { value: "ACTIVE", label: "활성", count: assets.filter(asset => asset.status === "ACTIVE").length }, { value: "INACTIVE", label: "비활성", count: assets.filter(asset => asset.status === "INACTIVE").length }].map(filter => (
              <button key={filter.value} type="button" aria-pressed={statusFilter === filter.value} onClick={() => { setStatusFilter(filter.value); setPage(0); }} className={`whitespace-nowrap rounded-lg px-3 py-1.5 !text-[13px] font-medium transition-colors ${statusFilter === filter.value ? "bg-fixops-primary text-white shadow-sm" : "text-fixops-muted hover:bg-fixops-background hover:text-fixops-text"}`}>
                {filter.label} <span className={statusFilter === filter.value ? "text-white/80" : "text-fixops-muted"}>{filter.count}</span>
              </button>
            ))}
          </div>
        </div>
      </div>}
      {loading && <p role="status">설비 목록 조회 중…</p>}
      {error && <Alert tone="error">{error}</Alert>}
      {!loading && !error && assets.length === 0 && <p className="py-10 text-center text-sm text-fixops-muted">등록된 설비가 없습니다.</p>}
      {!loading && !error && assets.length > 0 && filteredAssets.length === 0 && <p className="py-10 text-center text-sm text-fixops-muted">조건에 맞는 설비가 없습니다.</p>}
      {!loading && !error && visibleAssets.length > 0 && <>
        <div className="hidden overflow-x-auto rounded-lg border border-fixops-border sm:block"><table className="w-full min-w-[720px] text-left text-sm">
        <thead className="bg-fixops-background text-xs text-fixops-muted"><tr><th scope="col" className="px-4 py-3 font-semibold">설비코드</th><th scope="col" className="px-4 py-3 font-semibold">설비명</th><th scope="col" className="px-4 py-3 font-semibold">카테고리</th><th scope="col" className="px-4 py-3 font-semibold">설치 위치</th><th scope="col" className="px-4 py-3 font-semibold">상태</th>{writable && <th scope="col" className="px-4 py-3 font-semibold">작업</th>}</tr></thead>
        <tbody>{visibleAssets.map(asset => <tr key={asset.id} tabIndex={0} onClick={() => setSelectedAsset(asset)} onKeyDown={event => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedAsset(asset); } }} className="cursor-pointer border-t border-fixops-border align-middle hover:bg-fixops-background">
          <td className="px-4 py-3 font-medium">{asset.assetCode}</td><td className="px-4 py-3"><p className="font-semibold">{asset.name}</p>{asset.description && <p className="mt-1 text-xs text-fixops-muted">{asset.description}</p>}</td><td className="px-4 py-3">{asset.categoryName || "—"}</td><td className="px-4 py-3">{locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`}</td><td className="whitespace-nowrap px-4 py-3"><StatusBadge status={asset.status} /></td>
          {writable && <td className="whitespace-nowrap px-4 py-3"><Button variant="secondary" className="min-h-9 whitespace-nowrap px-3" onClick={event => { event.stopPropagation(); setForm({ asset }); }}>수정</Button></td>}
        </tr>)}</tbody>
        </table></div>
        {/* 모바일은 가로 표 대신 카드를 누르면 상세 팝업을 열고, 수정은 팝업 안에서만 제공한다. */}
        <div className="grid gap-3 sm:hidden">{visibleAssets.map(asset => <button key={asset.id} type="button" onClick={() => setSelectedAsset(asset)} className="grid gap-3 rounded-xl border border-fixops-border bg-white p-4 text-left hover:border-fixops-primary">
          <div className="flex items-start justify-between gap-3"><span className="break-words font-semibold">{asset.name}</span><StatusBadge status={asset.status} /></div>
          {asset.description && <p className="line-clamp-2 text-xs text-fixops-muted">{asset.description}</p>}
          <dl className="grid grid-cols-[76px_1fr] gap-2 text-sm"><dt className="text-fixops-muted">설비코드</dt><dd className="break-all">{asset.assetCode || "—"}</dd><dt className="text-fixops-muted">카테고리</dt><dd className="break-words">{asset.categoryName || "—"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd className="break-words">{locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`}</dd></dl>
        </button>)}</div>
        {filteredAssets.length > pageSize && <div className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border pt-3 text-sm"><span className="text-fixops-muted">{currentPage + 1} / {pageCount}페이지 · 총 {filteredAssets.length}개</span><div className="flex gap-2"><Button type="button" variant="secondary" className="min-h-9 px-3" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>이전</Button><Button type="button" variant="secondary" className="min-h-9 px-3" disabled={currentPage + 1 >= pageCount} onClick={() => setPage(currentPage + 1)}>다음</Button></div></div>}
      </>}
    </Card>
    <AssetDetailModal open={!!selectedAsset} asset={selectedAsset} locationPath={selectedAsset ? locationPaths.get(String(selectedAsset.locationId)) : ""} organizationId={organizationId} complexId={complexId} role={role} writable={writable} onClose={() => setSelectedAsset(null)} onEdit={() => { setForm({ asset: selectedAsset }); setSelectedAsset(null); }} />
    {form && writable && <AssetFormModal organizationId={organizationId} complexId={complexId} kind={kind} siteCode={complex?.kapt_code || ""} asset={form.asset} locations={locations} onClose={() => setForm(null)} onSave={save} />}
  </>;
}
