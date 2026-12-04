import { useEffect, useMemo, useState } from "react";
import { Alert, Button, Card, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { createAsset, listAssets, updateAsset } from "./assetApi";
import { locationPathMap } from "./locationRules";
import AssetFormModal from "./AssetFormModal";
import { orders } from "../workorder/api/workOrderApi";
import { labels } from "../workorder/utils/constants";
import { formatDate } from "../workorder/utils/dateTime";

function AssetWorkHistory({ organizationId, complexId, asset, role }) {
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const allowed = role === "ADMIN" || role === "TECHNICIAN";

  useEffect(() => {
    if (!allowed || !asset) return;
    const controller = new AbortController();
    setLoading(true);
    setError("");
    orders.list(role === "TECHNICIAN", {
      organizationId,
      ...(complexId != null ? { complexId } : {}),
      assetId: asset.id,
      page,
      size: 10,
    }, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(e => { if (!controller.signal.aborted) { setData(null); setError(explainError(e)); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [allowed, asset, complexId, organizationId, page, role]);

  useEffect(() => { setPage(0); setData(null); }, [asset?.id]);

  if (!allowed) return <p className="text-sm text-fixops-muted">작업 이력은 관리자 또는 현장 기술자 권한으로 확인할 수 있습니다.</p>;
  const totalPages = data?.totalPages ?? 0;
  const orders = data?.content ?? [];
  return <div className="grid gap-4">
    {loading ? <p role="status" className="py-6 text-sm text-fixops-muted">전체 작업 이력을 불러오는 중…</p>
      : error ? <Alert tone="error">작업 이력을 불러오지 못했습니다. {error}</Alert>
        : orders.length === 0 ? <p className="py-6 text-sm text-fixops-muted">연결된 작업 이력이 없습니다.</p>
          : <ol className="relative ml-2 grid gap-0 border-l border-fixops-border">{orders.map(order => (
            <li key={order.id} className="relative grid gap-2 pb-6 pl-6 last:pb-0">
              <span aria-hidden="true" className="absolute -left-[5px] top-1.5 h-2.5 w-2.5 rounded-full border-2 border-fixops-primary bg-white" />
              <div className="flex flex-wrap items-center justify-between gap-2"><h4 className="font-semibold">{order.title || `작업지시 #${order.id}`}</h4><span className="rounded-full bg-fixops-background px-3 py-1 text-xs font-semibold">{labels[order.status] || order.status || "상태 확인 중"}</span></div>
              <p className="text-xs text-fixops-muted">{formatDate(order.createdAt)} · 작업지시 #{order.id} · 우선순위 {labels[order.priority] || order.priority || "—"}</p>
              {order.description && <p className="whitespace-pre-wrap text-sm text-fixops-muted">{order.description}</p>}
            </li>
          ))}</ol>}
    {!loading && !error && totalPages > 1 && <div className="flex items-center justify-between border-t border-fixops-border pt-3 text-sm"><span className="text-fixops-muted">총 {data.totalElements}건 · {page + 1} / {totalPages}페이지</span><div className="flex gap-2"><Button variant="secondary" disabled={page === 0} onClick={() => setPage(value => value - 1)}>이전</Button><Button variant="secondary" disabled={page + 1 >= totalPages} onClick={() => setPage(value => value + 1)}>다음</Button></div></div>}
  </div>;
}

export default function AssetListPanel({ organizationId, complexId, kind, complex, locations, locationsLoading, locationsError, writable, role }) {
  const [assets, setAssets] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null);
  const [selectedAsset, setSelectedAsset] = useState(null);
  const locationPaths = useMemo(
    () => locationPathMap(locations),
    [locations],
  );

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError("");
    listAssets(organizationId, complexId, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setAssets(data);
      })
      .catch(e => {
        if (!controller.signal.aborted) {
          setAssets([]);
          setError(explainError(e));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [organizationId, complexId, revision]);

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

  return (
    <>
      {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
      {locationsError && writable && <div className="mb-4"><Alert tone="error">위치 정보를 조회하지 못해 설비를 등록할 수 없습니다. {locationsError}</Alert></div>}
      {!locationsLoading && !locationsError && !hasActiveLocation && writable && (
        <div className="mb-4"><Alert>설비 등록 전에 활성 위치를 먼저 등록해 주세요.</Alert></div>
      )}
      <Card className="grid content-start gap-4 p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          {selectedAsset ? <div className="flex items-center gap-3">
            <Button variant="secondary" onClick={() => setSelectedAsset(null)}>← 설비 목록</Button>
            <div><h2 className="font-bold">{selectedAsset.name}</h2><p className="mt-1 text-sm text-fixops-muted">설비 상세 및 전체 작업 이력</p></div>
          </div> : <div>
            <h2 className="font-bold">설비 목록</h2>
            {!loading && !error && <p className="mt-1 text-sm text-fixops-muted">총 {assets.length}개 · 설비를 선택하면 상세 정보와 전체 작업 이력을 확인할 수 있습니다.</p>}
          </div>}
          <div className="flex gap-2">
            {!selectedAsset && <Button
              variant="secondary"
              disabled={loading}
              onClick={() => { setNotice(""); setRevision(value => value + 1); }}
            >새로고침</Button>}
            {writable && (selectedAsset ? <Button onClick={() => { setNotice(""); setForm({ asset: selectedAsset }); }}>설비 수정</Button> : <Button
              disabled={locationsLoading || !!locationsError || !hasActiveLocation}
              onClick={() => { setNotice(""); setForm({ asset: null }); }}
            >설비 등록</Button>)}
          </div>
        </div>

        {selectedAsset ? <div className="grid gap-6 pt-2 lg:grid-cols-[minmax(0,0.7fr)_minmax(0,1.3fr)]">
          <dl className="grid content-start grid-cols-[96px_1fr] gap-3 text-sm">
            <dt className="text-fixops-muted">설비코드</dt><dd className="break-all font-medium">{selectedAsset.assetCode || "—"}</dd>
            <dt className="text-fixops-muted">카테고리</dt><dd>{selectedAsset.categoryName || "미분류"}</dd>
            <dt className="text-fixops-muted">설치 위치</dt><dd>{locationPaths.get(String(selectedAsset.locationId)) || `위치 #${selectedAsset.locationId}`}</dd>
            <dt className="text-fixops-muted">상태</dt><dd><StatusBadge status={selectedAsset.status} /></dd>
            <dt className="text-fixops-muted">설명</dt><dd className="whitespace-pre-wrap">{selectedAsset.description || "등록된 설명이 없습니다."}</dd>
          </dl>
          <div className="grid content-start gap-4"><div><h3 className="font-bold">전체 작업 이력</h3><p className="mt-1 text-sm text-fixops-muted">최신순으로 표시하며, 페이지를 이동해 이전 내역을 확인할 수 있습니다.</p></div><AssetWorkHistory organizationId={organizationId} complexId={complexId} asset={selectedAsset} role={role} /></div>
        </div> : <>
        {loading && <p role="status">설비 목록 조회 중…</p>}
        {error && <Alert tone="error">{error}</Alert>}
        {!loading && !error && assets.length === 0 && <p className="py-10 text-center text-sm text-fixops-muted">등록된 설비가 없습니다.</p>}
        {!loading && !error && assets.length > 0 && (
          <div className="overflow-x-auto rounded-lg border border-fixops-border">
            <table className="w-full min-w-[720px] text-left text-sm">
              <thead className="bg-fixops-background text-xs text-fixops-muted">
                <tr>
                  <th scope="col" className="px-4 py-3 font-semibold">설비코드</th>
                  <th scope="col" className="px-4 py-3 font-semibold">설비명</th>
                  <th scope="col" className="px-4 py-3 font-semibold">카테고리</th>
                  <th scope="col" className="px-4 py-3 font-semibold">설치 위치</th>
                  <th scope="col" className="px-4 py-3 font-semibold">상태</th>
                  {writable && <th scope="col" className="px-4 py-3 font-semibold">작업</th>}
                </tr>
              </thead>
              <tbody>
                {assets.map(asset => (
                  <tr key={asset.id} tabIndex={0} onClick={() => setSelectedAsset(asset)} onKeyDown={event => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedAsset(asset); } }} className={`cursor-pointer border-t border-fixops-border align-middle hover:bg-fixops-background ${String(selectedAsset?.id) === String(asset.id) ? "bg-blue-50" : ""}`}>
                    <td className="px-4 py-3 font-medium">{asset.assetCode}</td>
                    <td className="px-4 py-3">
                      <p className="font-semibold">{asset.name}</p>
                      {asset.description && <p className="mt-1 text-xs text-fixops-muted">{asset.description}</p>}
                    </td>
                    <td className="px-4 py-3">{asset.categoryName || "—"}</td>
                    <td className="px-4 py-3">{locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`}</td>
                    <td className="px-4 py-3"><StatusBadge status={asset.status} /></td>
                    {writable && <td className="px-4 py-3"><Button
                      variant="secondary"
                      className="min-h-9 px-3"
                      onClick={event => { event.stopPropagation(); setNotice(""); setForm({ asset }); }}
                    >수정</Button></td>}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        </>}
      </Card>
      {form && writable && <AssetFormModal
        organizationId={organizationId}
        complexId={complexId}
        kind={kind}
        siteCode={complex?.kapt_code || ""}
        asset={form.asset}
        locations={locations}
        onClose={() => setForm(null)}
        onSave={save}
      />}
    </>
  );
}
