import { useEffect, useMemo, useState } from "react";
import { Alert, Button, Card, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { createAsset, listAssets, updateAsset } from "./assetApi";
import { locationPathMap } from "./locationRules";
import AssetFormModal from "./AssetFormModal";
import AssetDetailModal from "./AssetDetailModal";

export default function AssetListPanel({ organizationId, complexId, kind, complex, locations, locationsLoading, locationsError, writable, role, openAssetId = null, onAssetDetailOpened }) {
  const [assets, setAssets] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null);
  const [selectedAsset, setSelectedAsset] = useState(null);
  const locationPaths = useMemo(() => locationPathMap(locations), [locations]);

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
      setNotice("설비 정보를 수정했습니다.");
    } else {
      await createAsset(organizationId, complexId, values);
      setNotice("설비를 등록했습니다.");
    }
    setRevision(value => value + 1);
  }

  const hasActiveLocation = locations.some(location => location.status === "ACTIVE");

  return <>
    {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
    {locationsError && writable && <div className="mb-4"><Alert tone="error">위치 정보를 조회하지 못해 설비를 등록할 수 없습니다. {locationsError}</Alert></div>}
    {!locationsLoading && !locationsError && !hasActiveLocation && writable && <div className="mb-4"><Alert>설비 등록 전에 활성 위치를 먼저 등록해 주세요.</Alert></div>}
    <Card className="grid content-start gap-4 p-6">
      <div className="flex flex-wrap items-center justify-between gap-2"><div><h2 className="font-bold">설비 목록</h2>{!loading && !error && <p className="mt-1 text-sm text-fixops-muted">총 {assets.length}개 · 설비를 선택하면 상세 정보와 전체 작업 이력을 확인할 수 있습니다.</p>}</div>
        <div className="flex gap-2"><Button variant="secondary" disabled={loading} onClick={() => { setNotice(""); setRevision(value => value + 1); }}>새로고침</Button>{writable && <Button disabled={locationsLoading || !!locationsError || !hasActiveLocation} onClick={() => { setNotice(""); setForm({ asset: null }); }}>설비 등록</Button>}</div>
      </div>
      {loading && <p role="status">설비 목록 조회 중…</p>}
      {error && <Alert tone="error">{error}</Alert>}
      {!loading && !error && assets.length === 0 && <p className="py-10 text-center text-sm text-fixops-muted">등록된 설비가 없습니다.</p>}
      {!loading && !error && assets.length > 0 && <>
        <div className="hidden overflow-x-auto rounded-lg border border-fixops-border sm:block"><table className="w-full min-w-[720px] text-left text-sm">
        <thead className="bg-fixops-background text-xs text-fixops-muted"><tr><th scope="col" className="px-4 py-3 font-semibold">설비코드</th><th scope="col" className="px-4 py-3 font-semibold">설비명</th><th scope="col" className="px-4 py-3 font-semibold">카테고리</th><th scope="col" className="px-4 py-3 font-semibold">설치 위치</th><th scope="col" className="px-4 py-3 font-semibold">상태</th>{writable && <th scope="col" className="px-4 py-3 font-semibold">작업</th>}</tr></thead>
        <tbody>{assets.map(asset => <tr key={asset.id} tabIndex={0} onClick={() => setSelectedAsset(asset)} onKeyDown={event => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedAsset(asset); } }} className="cursor-pointer border-t border-fixops-border align-middle hover:bg-fixops-background">
          <td className="px-4 py-3 font-medium">{asset.assetCode}</td><td className="px-4 py-3"><p className="font-semibold">{asset.name}</p>{asset.description && <p className="mt-1 text-xs text-fixops-muted">{asset.description}</p>}</td><td className="px-4 py-3">{asset.categoryName || "—"}</td><td className="px-4 py-3">{locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`}</td><td className="whitespace-nowrap px-4 py-3"><StatusBadge status={asset.status} /></td>
          {writable && <td className="whitespace-nowrap px-4 py-3"><Button variant="secondary" className="min-h-9 whitespace-nowrap px-3" onClick={event => { event.stopPropagation(); setNotice(""); setForm({ asset }); }}>수정</Button></td>}
        </tr>)}</tbody>
        </table></div>
        {/* 모바일은 가로 표 대신 카드를 누르면 상세 팝업을 열고, 수정은 팝업 안에서만 제공한다. */}
        <div className="grid gap-3 sm:hidden">{assets.map(asset => <button key={asset.id} type="button" onClick={() => setSelectedAsset(asset)} className="grid gap-3 rounded-xl border border-fixops-border bg-white p-4 text-left hover:border-fixops-primary">
          <div className="flex items-start justify-between gap-3"><span className="break-words font-semibold">{asset.name}</span><StatusBadge status={asset.status} /></div>
          {asset.description && <p className="line-clamp-2 text-xs text-fixops-muted">{asset.description}</p>}
          <dl className="grid grid-cols-[76px_1fr] gap-2 text-sm"><dt className="text-fixops-muted">설비코드</dt><dd className="break-all">{asset.assetCode || "—"}</dd><dt className="text-fixops-muted">카테고리</dt><dd className="break-words">{asset.categoryName || "—"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd className="break-words">{locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`}</dd></dl>
        </button>)}</div>
      </>}
    </Card>
    <AssetDetailModal open={!!selectedAsset} asset={selectedAsset} locationPath={selectedAsset ? locationPaths.get(String(selectedAsset.locationId)) : ""} organizationId={organizationId} complexId={complexId} role={role} writable={writable} onClose={() => setSelectedAsset(null)} onEdit={() => { setForm({ asset: selectedAsset }); setSelectedAsset(null); }} />
    {form && writable && <AssetFormModal organizationId={organizationId} complexId={complexId} kind={kind} siteCode={complex?.kapt_code || ""} asset={form.asset} locations={locations} onClose={() => setForm(null)} onSave={save} />}
  </>;
}
