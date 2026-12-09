import { allowsAdminOperation } from "../member/businessPermissionPolicy.mjs";
import { useEffect, useRef, useState } from "react";
import { useOrganization } from "../member/OrganizationProvider";
import { Alert, Button, Card, StatusBadge } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
import { explainError } from "../../api/errors";
import { listLocations, createLocation, updateLocation } from "./locationApi";
import { allowedTypes, displayLocationName, LOCATION_LABELS } from "./locationRules";
import LocationTree from "./LocationTree";
import LocationFormModal from "./LocationFormModal";
import BuildingUnitImport from "./BuildingUnitImport";
import AssetListPanel from "./AssetListPanel";
import AssetOverviewPanel from "./AssetOverviewPanel";

function Workspace({ organizationId, complexId, kind, role, writable, assetWritable, complex }) {
  const [activeTab, setActiveTab] = useState("overview");
  const [items, setItems] = useState([]);
  const [selectedId, setSelectedId] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null);
  const [assetToOpen, setAssetToOpen] = useState(null);
  const rootCreationAttempt = useRef(null);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError("");
    listLocations(organizationId, complexId, controller.signal).then(data => {
      if (!controller.signal.aborted) {
        setItems(data);
        setSelectedId(old => data.some(x => String(x.id) === String(old)) ? old : data[0]?.id ?? null);
      }
    }).catch(e => {
      if (!controller.signal.aborted) { setItems([]); setError(explainError(e)); }
    }).finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [organizationId, complexId, revision]);
  useEffect(() => {
    // 승인된 공동주택 단지에 루트가 없으면 Asset 화면 진입 시 단지 정보로 한 번 자동 생성한다.
    if (kind !== "BUILDING" || !writable || complexId == null || loading || error) return;
    const rootExists = items.some(item => item.locationType === "COMPLEX" && item.parentId == null);
    if (rootExists) return;

    const scopeKey = `${organizationId}:${complexId}`;
    if (rootCreationAttempt.current === scopeKey) return;
    rootCreationAttempt.current = scopeKey;
    const displayName = String(complex?.display_name || complex?.name || `단지 #${complexId}`).trim();
    const kaptCode = String(complex?.kapt_code || `C${complexId}`).trim();
    createLocation(organizationId, complexId, {
      parentId: null,
      locationType: "COMPLEX",
      code: kaptCode,
      name: displayName,
    }).then(() => {
      setNotice("선택한 단지의 루트 위치를 자동으로 추가했습니다.");
      setRevision(value => value + 1);
    }).catch(e => {
      // 다른 관리자가 먼저 만들었을 수 있으므로 충돌이면 목록만 다시 읽는다.
      if (e?.response?.status === 409) {
        setRevision(value => value + 1);
        return;
      }
      setError(explainError(e));
    });
  }, [kind, writable, organizationId, complexId, complex, loading, error, items]);
  const selected = items.find(x => String(x.id) === String(selectedId));
  const hasBuildingRoot = kind === "BUILDING" && items.some(item => item.locationType === "COMPLEX" && item.parentId == null);
  const parent = selected && items.find(x => x.id === selected.parentId);
  function openAssetHistory(assetId) {
    // 요약에서 요청한 설비를 설비 관리 탭이 열린 뒤 상세 팝업으로 전달한다.
    setAssetToOpen(assetId);
    setActiveTab("assets");
  }
  async function save(values) {
    if (!writable || !form) throw new Error("ACCESS_DENIED");
    const saved = form.item
      ? await updateLocation(organizationId, complexId, form.item.id, values)
      : await createLocation(organizationId, complexId, values);
    setSelectedId(saved.id); setForm(null); setNotice("위치 정보를 저장했습니다."); setRevision(v => v + 1);
  }
  return <>
    {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
    {activeTab === "locations" && error && <div className="mb-4"><Alert tone="error">{error}</Alert></div>}
    {/* 같은 조직·단지 범위에서 자산 요약, 위치, 설비 화면을 전환한다. */}
    <div role="group" aria-label="위치·설비 관리" className="mb-5 flex gap-2 border-b border-fixops-border">
      <button
        type="button"
        aria-pressed={activeTab === "overview"}
        className={`border-b-2 px-4 py-3 text-sm font-semibold ${activeTab === "overview" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
        onClick={() => setActiveTab("overview")}
      >자산 관리</button>
      <button
        type="button"
        aria-pressed={activeTab === "locations"}
        className={`border-b-2 px-4 py-3 text-sm font-semibold ${activeTab === "locations" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
        onClick={() => setActiveTab("locations")}
      >위치 관리</button>
      <button
        type="button"
        aria-pressed={activeTab === "assets"}
        className={`border-b-2 px-4 py-3 text-sm font-semibold ${activeTab === "assets" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
        onClick={() => setActiveTab("assets")}
      >설비 관리</button>
    </div>
    {activeTab === "overview" ? (
      <div id="asset-overview-panel" role="tabpanel">
        <AssetOverviewPanel
          organizationId={organizationId}
          complexId={complexId}
          locations={items}
          locationsLoading={loading}
          locationsError={error}
          onRefreshLocations={() => setRevision(v => v + 1)}
          onOpenAssetHistory={openAssetHistory}
          role={role}
        />
      </div>
    ) : activeTab === "assets" ? (
      <div id="asset-management-panel" role="tabpanel">
        <AssetListPanel
          organizationId={organizationId}
          complexId={complexId}
          kind={kind}
          complex={complex}
          locations={items}
          locationsLoading={loading}
          locationsError={error}
          writable={assetWritable}
          role={role}
          openAssetId={assetToOpen}
          onAssetDetailOpened={() => setAssetToOpen(null)}
        />
      </div>
    ) : (
      <div id="location-management-panel" role="tabpanel">
        {writable && kind === "BUILDING" && <BuildingUnitImport organizationId={organizationId} complexId={complexId} complex={complex} locationsLoading={loading} locationsError={error} roots={items.filter(x => x.locationType === "COMPLEX" && x.status === "ACTIVE" && x.parentId == null)} onImported={() => setRevision(v => v+1)} />}
        <div className="grid gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
          <Card className="grid content-start gap-4 p-6">
            <div className="flex flex-wrap items-center justify-between gap-2"><h2 className="font-bold">위치 계층</h2><div className="flex flex-wrap gap-2"><Button variant="secondary" disabled={loading || !!form} onClick={() => { setNotice(""); setRevision(v => v + 1); }}>새로고침</Button>{writable && !hasBuildingRoot && <Button disabled={loading || !!error || !!form} onClick={() => setForm({ parent: null })}>루트 위치 추가</Button>}</div></div>
            {loading ? <p role="status">위치 목록 조회 중…</p> : items.length ? (
              <LocationTree items={items} selectedId={selectedId} onSelect={setSelectedId} />
            ) : !error && <p className="text-sm text-fixops-muted">등록된 위치가 없습니다.</p>}
          </Card>
          <Card className="grid content-start gap-4 p-6">
            <h2 className="font-bold">위치 상세</h2>
            {!selected || loading ? <p className="text-sm text-fixops-muted">위치를 선택해 주세요.</p> : <>
              <dl className="grid grid-cols-[100px_1fr] gap-3 text-sm">
                <dt>위치명</dt><dd className="break-words">{displayLocationName(selected)}</dd>
                <dt>유형</dt><dd>{LOCATION_LABELS[selected.locationType]}</dd>
                <dt>코드</dt><dd className="break-words">{selected.code}</dd>
                <dt>상위 위치</dt><dd>{parent ? displayLocationName(parent) : "—"}</dd>
                <dt>상태</dt><dd><StatusBadge status={selected.status} /></dd>
              </dl>
              {writable ? <div className="flex flex-wrap gap-2"><Button variant="secondary" onClick={() => setForm({ item: selected })}>위치 수정</Button><Button disabled={!allowedTypes(kind, selected).length} onClick={() => setForm({ parent: selected })}>하위 위치 추가</Button></div> : <Alert>현장 기술자는 위치 정보를 조회할 수 있습니다.</Alert>}
            </>}
          </Card>
        </div>
        {form && writable && <LocationFormModal kind={kind} complex={complex} parent={form.parent} item={form.item} onClose={() => setForm(null)} onSave={save} />}
      </div>
    )}
  </>;
}
export default function LocationManagementPage() {
  const scope = useOrganization();
  const { activeOrganizationId, activeOrganizationKind, activeComplexId, activeRole, complexes } = scope;
  const building = activeOrganizationKind === "BUILDING";
  const complex = complexes.find(x => String(x.id) === String(activeComplexId));
  const valid = activeOrganizationId != null && (activeOrganizationKind === "FACTORY" || (building && complex && ["ADMIN","TECHNICIAN"].includes(complex.access_scope)));
  const writable = activeRole === "ADMIN" && (!building || complex?.access_scope === "ADMIN") && allowsAdminOperation(scope,"LOCATION_WRITE");
  const assetWritable = activeRole === "ADMIN" && (!building || complex?.access_scope === "ADMIN") && allowsAdminOperation(scope,"ASSET_WRITE");
  return <>
    <PageHeader title="위치·설비 관리" description="위치 계층을 구성하고, 각 위치에 설치된 설비를 등록·관리합니다." />
    {!valid ? <Alert>접근 권한이 있는 업무 조직 및 단지를 선택해 주세요.</Alert> : <Workspace key={JSON.stringify([activeOrganizationId, building ? activeComplexId : null, activeRole, writable, assetWritable])} organizationId={activeOrganizationId} complexId={building ? activeComplexId : null} kind={activeOrganizationKind} role={activeRole} writable={writable} assetWritable={assetWritable} complex={complex} />}
  </>;
}
