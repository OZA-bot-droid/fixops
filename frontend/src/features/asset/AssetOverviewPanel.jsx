import { useEffect, useMemo, useState } from "react";
import { Alert, Button, Card, Field, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { listAssets } from "./assetApi";
import { locationPathMap } from "./locationRules";
import { orders } from "../workorder/api/workOrderApi";
import { labels } from "../workorder/utils/constants";
import { formatDate } from "../workorder/utils/dateTime";

function SummaryCard({ label, value, detail }) {
  return <Card className="grid gap-2 p-5"><p className="text-sm font-medium text-fixops-muted">{label}</p><p className="text-3xl font-bold text-fixops-text">{value}</p>{detail && <p className="text-xs text-fixops-muted">{detail}</p>}</Card>;
}

function ViewButton({ active, children, onClick, label }) {
  return <button type="button" aria-label={label} aria-pressed={active} onClick={onClick} className={`rounded-lg border px-3 py-2 text-sm font-medium ${active ? "border-fixops-primary bg-blue-50 text-fixops-primary" : "border-fixops-border text-fixops-muted hover:bg-fixops-background"}`}>{children}</button>;
}

// 현재 조직의 자산을 검색하고 선택 설비의 정보와 최근 작업지시를 보여준다.
export default function AssetOverviewPanel({ organizationId, complexId, locations, locationsLoading, locationsError, onRefreshLocations, role }) {
  const [assets, setAssets] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const [keyword, setKeyword] = useState("");
  const [category, setCategory] = useState("");
  const [status, setStatus] = useState("");
  const [view, setView] = useState("list");
  const [selectedId, setSelectedId] = useState(null);
  const [workOrders, setWorkOrders] = useState([]);
  const [workOrderLoading, setWorkOrderLoading] = useState(false);
  const [workOrderError, setWorkOrderError] = useState("");
  const [workOrderCount, setWorkOrderCount] = useState(0);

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
  const categoryCounts = useMemo(() => {
    const counts = new Map();
    assets.forEach(asset => { const name = asset.categoryName || "미분류"; counts.set(name, (counts.get(name) || 0) + 1); });
    return [...counts.entries()].sort((a, b) => a[0].localeCompare(b[0], "ko"));
  }, [assets]);
  const filteredAssets = useMemo(() => {
    const query = keyword.trim().toLocaleLowerCase("ko-KR");
    return assets.filter(asset => {
      const location = locationPaths.get(String(asset.locationId)) || "";
      const matches = !query || [asset.name, asset.assetCode, asset.categoryName, location].some(value => String(value || "").toLocaleLowerCase("ko-KR").includes(query));
      return matches && (!category || (asset.categoryName || "미분류") === category) && (!status || asset.status === status);
    });
  }, [assets, category, keyword, locationPaths, status]);
  const selectedAsset = assets.find(asset => String(asset.id) === String(selectedId));
  const activeLocationCount = locationsLoading || locationsError ? "—" : locations.filter(location => location.status === "ACTIVE").length;
  const historyAllowed = role === "ADMIN" || role === "TECHNICIAN";

  useEffect(() => {
    if (!selectedAsset || !historyAllowed) {
      setWorkOrders([]); setWorkOrderCount(0); setWorkOrderError(""); setWorkOrderLoading(false); return;
    }
    const controller = new AbortController();
    setWorkOrderLoading(true); setWorkOrderError("");
    const params = { organizationId, ...(complexId != null ? { complexId } : {}), assetId: selectedAsset.id, page: 0, size: 3 };
    orders.list(role === "TECHNICIAN", params, controller.signal).then(page => {
      if (!controller.signal.aborted) { setWorkOrders(page?.content ?? []); setWorkOrderCount(page?.totalElements ?? page?.content?.length ?? 0); }
    }).catch(e => {
      if (!controller.signal.aborted) { setWorkOrders([]); setWorkOrderCount(0); setWorkOrderError(explainError(e)); }
    }).finally(() => { if (!controller.signal.aborted) setWorkOrderLoading(false); });
    return () => controller.abort();
  }, [organizationId, complexId, historyAllowed, role, selectedAsset?.id]);

  function refresh() { onRefreshLocations?.(); setRevision(value => value + 1); }
  const locationName = asset => locationPaths.get(String(asset.locationId)) || `위치 #${asset.locationId}`;

  return <div className="grid gap-5">
    <div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-lg font-bold">자산 관리 요약</h2><p className="mt-1 text-sm text-fixops-muted">설비를 찾아 정보를 확인하고 최근 작업 이력을 살펴봅니다.</p></div><Button variant="secondary" disabled={loading || locationsLoading} onClick={refresh}>새로고침</Button></div>
    {locationsError && <Alert tone="error">위치 현황을 불러오지 못했습니다. {locationsError}</Alert>}
    {error && <Alert tone="error">설비 목록을 불러오지 못했습니다. {error}</Alert>}
    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <SummaryCard label="전체 위치" value={locationsLoading || locationsError ? "—" : locations.length} detail="위치 계층에 등록된 위치" />
      <SummaryCard label="활성 위치" value={activeLocationCount} detail="현재 사용할 수 있는 위치" />
      <SummaryCard label="전체 설비" value={loading || error ? "—" : assets.length} detail="현재 조직 범위의 설비" />
      <SummaryCard label="활성 설비" value={loading || error ? "—" : assets.filter(asset => asset.status === "ACTIVE").length} detail="현재 사용 중인 설비" />
    </div>
    <Card className="grid gap-4 p-5">
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-[220px] flex-1"><Field label="설비 검색" placeholder="검색어를 입력하세요" value={keyword} onChange={event => setKeyword(event.target.value)} /></div>
        <div className="w-full sm:w-52"><Field label="카테고리" as="select" value={category} onChange={event => setCategory(event.target.value)}><option value="">전체 카테고리</option>{categoryCounts.map(([name]) => <option key={name} value={name}>{name}</option>)}</Field></div>
        <div className="w-full sm:w-40"><Field label="상태" as="select" value={status} onChange={event => setStatus(event.target.value)}><option value="">전체 상태</option><option value="ACTIVE">활성</option><option value="INACTIVE">비활성</option></Field></div>
        <div className="flex gap-2"><ViewButton active={view === "list"} label="목록 보기" onClick={() => setView("list")}>목록</ViewButton><ViewButton active={view === "card"} label="카드 보기" onClick={() => setView("card")}>카드</ViewButton></div>
      </div>
      <p className="-mt-2 text-xs text-fixops-muted">설비명·코드·카테고리·설치 위치 중 하나로 검색합니다.</p>
      <div className="flex items-center justify-between text-sm text-fixops-muted"><span>검색 결과 {loading || error ? "—" : `${filteredAssets.length}개`}</span>{(keyword || category || status) && <button type="button" className="font-semibold text-fixops-primary" onClick={() => { setKeyword(""); setCategory(""); setStatus(""); }}>검색 조건 초기화</button>}</div>
      {loading ? <p role="status" className="py-8 text-center text-sm text-fixops-muted">설비 목록 조회 중…</p> : error ? null : filteredAssets.length === 0 ? <p className="py-8 text-center text-sm text-fixops-muted">조건에 맞는 설비가 없습니다.</p> : view === "list" ? (
        <div className="overflow-x-auto rounded-lg border border-fixops-border"><table className="w-full min-w-[680px] text-left text-sm"><thead className="bg-fixops-background text-xs text-fixops-muted"><tr>{["설비명", "설비코드", "카테고리", "설치 위치", "상태"].map(name => <th key={name} scope="col" className="px-4 py-3 font-semibold">{name}</th>)}</tr></thead><tbody>{filteredAssets.map(asset => <tr key={asset.id} className={`cursor-pointer border-t border-fixops-border align-middle hover:bg-fixops-background ${String(selectedId) === String(asset.id) ? "bg-blue-50" : ""}`} onClick={() => setSelectedId(asset.id)}><td className="px-4 py-3 font-semibold">{asset.name}</td><td className="px-4 py-3">{asset.assetCode || "—"}</td><td className="px-4 py-3">{asset.categoryName || "미분류"}</td><td className="px-4 py-3">{locationName(asset)}</td><td className="px-4 py-3"><StatusBadge status={asset.status} /></td></tr>)}</tbody></table></div>
      ) : <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">{filteredAssets.map(asset => <button key={asset.id} type="button" onClick={() => setSelectedId(asset.id)} className={`grid gap-3 rounded-xl border p-4 text-left transition hover:border-fixops-primary ${String(selectedId) === String(asset.id) ? "border-fixops-primary bg-blue-50" : "border-fixops-border"}`}><div className="flex items-start justify-between gap-3"><span className="font-bold">{asset.name}</span><StatusBadge status={asset.status} /></div><dl className="grid grid-cols-[76px_1fr] gap-2 text-sm"><dt className="text-fixops-muted">설비코드</dt><dd>{asset.assetCode || "—"}</dd><dt className="text-fixops-muted">카테고리</dt><dd>{asset.categoryName || "미분류"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd>{locationName(asset)}</dd></dl></button>)}</div>}
    </Card>
    {selectedAsset && <div className="grid gap-5 xl:grid-cols-[minmax(0,0.8fr)_minmax(0,1.2fr)]">
      <Card className="grid content-start gap-4 p-5"><div><p className="text-xs font-semibold text-fixops-muted">선택 설비</p><h3 className="mt-1 text-lg font-bold">{selectedAsset.name}</h3></div><dl className="grid grid-cols-[96px_1fr] gap-3 text-sm"><dt className="text-fixops-muted">설비코드</dt><dd className="break-all font-medium">{selectedAsset.assetCode || "—"}</dd><dt className="text-fixops-muted">카테고리</dt><dd>{selectedAsset.categoryName || "미분류"}</dd><dt className="text-fixops-muted">설치 위치</dt><dd>{locationName(selectedAsset)}</dd><dt className="text-fixops-muted">상태</dt><dd><StatusBadge status={selectedAsset.status} /></dd><dt className="text-fixops-muted">설명</dt><dd className="whitespace-pre-wrap">{selectedAsset.description || "등록된 설명이 없습니다."}</dd></dl></Card>
      <Card className="grid content-start gap-4 p-5"><div className="flex flex-wrap items-center justify-between gap-2"><div><h3 className="font-bold">최근 작업 이력</h3><p className="mt-1 text-sm text-fixops-muted">최신 3건을 표시합니다. 전체 {workOrderCount}건</p></div></div>
        {!historyAllowed ? <p className="py-6 text-sm text-fixops-muted">작업 이력은 관리자 또는 현장 기술자 권한으로 확인할 수 있습니다.</p> : workOrderLoading ? <p role="status" className="py-6 text-sm text-fixops-muted">작업 이력 조회 중…</p> : workOrderError ? <Alert tone="error">작업 이력을 불러오지 못했습니다. {workOrderError}</Alert> : workOrders.length === 0 ? <p className="py-6 text-sm text-fixops-muted">연결된 작업 이력이 없습니다.</p> : <ul className="divide-y divide-fixops-border">{workOrders.map(order => <li key={order.id} className="grid gap-2 py-3 first:pt-0 last:pb-0 sm:grid-cols-[1fr_auto] sm:items-center"><div><p className="font-semibold">{order.title || `작업지시 #${order.id}`}</p><p className="mt-1 text-xs text-fixops-muted">#{order.id} · {formatDate(order.createdAt)} · 우선순위 {labels[order.priority] || order.priority || "—"}</p></div><span className="w-fit rounded-full bg-fixops-background px-3 py-1 text-xs font-semibold">{labels[order.status] || order.status || "상태 확인 중"}</span></li>)}</ul>}
      </Card>
    </div>}
  </div>;
}
