import { useTabMotion } from "../../components/ui/TabTransition";
import { useToast } from "../../components/ui/ToastProvider";
import { allowsAdminOperation } from "../member/businessPermissionPolicy.mjs";
import { useEffect, useRef, useState } from "react";
import { useOrganization } from "../member/OrganizationProvider";
import { Alert, Button, Card, Field, StatusBadge } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
import { explainError } from "../../api/errors";
import { listLocations, createLocation, updateLocation } from "./locationApi";
import {
  allowedTypes,
  displayLocationName,
  displayBuildingName,
  LOCATION_LABELS,
} from "./locationRules";
import LocationTree from "./LocationTree";
import LocationFormModal from "./LocationFormModal";
import BuildingUnitImport from "./BuildingUnitImport";
import AssetListPanel from "./AssetListPanel";
import AssetOverviewPanel from "./AssetOverviewPanel";

function Workspace({
  organizationId,
  complexId,
  kind,
  role,
  writable,
  assetWritable,
  complex,
}) {
  const [activeTab, setActiveTab] = useState("overview");
  const tabMotionRef = useTabMotion(activeTab);
  const [items, setItems] = useState([]);
  const [selectedId, setSelectedId] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const { notify } = useToast();
  const [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null);
  const [formOpen, setFormOpen] = useState(false);
  const [assetToOpen, setAssetToOpen] = useState(null);
  const [unitSearch, setUnitSearch] = useState("");
  const [appliedUnitSearch, setAppliedUnitSearch] = useState("");
  const [unitStatusFilter, setUnitStatusFilter] = useState("ALL");
  const [buildingStatusFilter, setBuildingStatusFilter] = useState("ALL");
  const [mobileDetailsOpen, setMobileDetailsOpen] = useState(false);
  const rootCreationAttempt = useRef(null);
  const [rootCreating, setRootCreating] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError("");
    listLocations(organizationId, complexId, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) {
          setItems(data);
          setSelectedId((old) =>
            data.some((x) => String(x.id) === String(old))
              ? old
              : (data[0]?.id ?? null),
          );
        }
      })
      .catch((e) => {
        if (!controller.signal.aborted) {
          setItems([]);
          setError(explainError(e));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [organizationId, complexId, revision]);
  const hasBuildingRoot =
    kind === "BUILDING" &&
    items.some(
      (item) => item.locationType === "COMPLEX" && item.parentId == null,
    );
  useEffect(() => {
    // 승인된 공동주택 단지의 위치 목록에 루트가 없으면 화면 진입 후 한 번 자동 생성한다.
    if (
      kind !== "BUILDING" ||
      !writable ||
      complexId == null ||
      loading ||
      error ||
      form ||
      hasBuildingRoot
    )
      return;
    const scopeKey = `${organizationId}:${complexId}`;
    if (rootCreationAttempt.current === scopeKey) return;
    rootCreationAttempt.current = scopeKey;
    setRootCreating(true);
    const displayName =
      String(
        complex?.display_name || complex?.name || `단지 #${complexId}`,
      ).trim() || `단지 #${complexId}`;
    const kaptCode =
      String(complex?.kapt_code || `C${complexId}`).trim() || `C${complexId}`;
    createLocation(organizationId, complexId, {
      parentId: null,
      locationType: "COMPLEX",
      code: kaptCode,
      name: displayName,
    })
      .then(() => {
        notify("선택한 단지의 루트 위치를 자동으로 추가했습니다.", {
          tone: "success",
        });
        setLoading(true);
        setRevision((value) => value + 1);
      })
      .catch((e) => {
        if (e?.response?.status === 409) {
          // 다른 관리자가 먼저 생성했을 수 있으므로 목록을 다시 조회한다.
          setLoading(true);
          setRevision((value) => value + 1);
          return;
        }
        // 조회 오류와 구분해 수동 등록 경로를 막지 않는다.
        notify(
          `루트 위치 자동 등록에 실패했습니다. 수동으로 등록할 수 있습니다. ${explainError(e)}`,
          { tone: "error" },
        );
      })
      .finally(() => setRootCreating(false));
  }, [
    kind,
    writable,
    organizationId,
    complexId,
    complex,
    loading,
    error,
    form,
    hasBuildingRoot,
    notify,
  ]);
  const selected = items.find((x) => String(x.id) === String(selectedId));
  const parent = selected && items.find((x) => x.id === selected.parentId);
  const buildings = items.filter((item) => item.locationType === "BUILDING");
  const visibleBuildings =
    buildingStatusFilter === "ALL"
      ? buildings
      : buildings.filter((item) => item.status === buildingStatusFilter);
  const selectedBuilding =
    selected?.locationType === "BUILDING"
      ? selected
      : selected?.locationType === "UNIT" && parent?.locationType === "BUILDING"
        ? parent
        : null;
  const activeBuilding =
    selectedBuilding &&
    visibleBuildings.some(
      (item) => String(item.id) === String(selectedBuilding.id),
    )
      ? selectedBuilding
      : null;
  const buildingUnits = activeBuilding
    ? items
        .filter(
          (item) =>
            item.parentId === activeBuilding.id && item.locationType === "UNIT",
        )
        .sort((a, b) =>
          displayLocationName(a).localeCompare(displayLocationName(b), "ko", {
            numeric: true,
          }),
        )
    : [];
  const buildingCount = buildings.length;
  // 검색 버튼을 누른 뒤 호수 이름과 코드를 기준으로 목록을 필터링한다.
  const matchingBuildingUnits = buildingUnits.filter((unit) => {
    const query = appliedUnitSearch.toLocaleLowerCase("ko");
    const matchesSearch =
      !query ||
      [displayLocationName(unit), unit.code].some((value) =>
        String(value || "")
          .toLocaleLowerCase("ko")
          .includes(query),
      );
    const matchesStatus =
      unitStatusFilter === "ALL" || unit.status === unitStatusFilter;
    return matchesSearch && matchesStatus;
  });
  useEffect(() => {
    setUnitSearch("");
    setAppliedUnitSearch("");
    setUnitStatusFilter("ALL");
  }, [activeBuilding?.id]);
  function filterBuildingsByStatus(status) {
    setBuildingStatusFilter(status);
    const nextVisible =
      status === "ALL"
        ? buildings
        : buildings.filter((item) => item.status === status);
    if (
      selectedBuilding &&
      !nextVisible.some(
        (item) => String(item.id) === String(selectedBuilding.id),
      )
    ) {
      setSelectedId(
        nextVisible[0]?.id ??
          items.find(
            (item) => item.locationType === "COMPLEX" && item.parentId == null,
          )?.id ??
          null,
      );
    }
  }
  function openAssetHistory(assetId) {
    // 요약에서 요청한 설비를 설비 관리 탭이 열린 뒤 상세 팝업으로 전달한다.
    setAssetToOpen(assetId);
    setActiveTab("assets");
  }
  function openLocationForm(values) {
    setForm(values);
    setFormOpen(true);
  }
  async function save(values) {
    if (!writable || !form) throw new Error("ACCESS_DENIED");
    const saved = form.item
      ? await updateLocation(organizationId, complexId, form.item.id, values)
      : await createLocation(organizationId, complexId, values);
    setSelectedId(saved.id);
    notify("위치 정보를 저장했습니다.", { tone: "success" });
    setRevision((v) => v + 1);
  }
  const locationDetails = (
    <>
      <h2 className="hidden text-center font-bold md:block">위치 상세</h2>
      {!selected || loading ? (
        <p className="text-sm text-fixops-muted">위치를 선택해 주세요.</p>
      ) : (
        <>
          <dl className="mx-auto grid w-full max-w-xs grid-cols-2 gap-2 text-center text-sm">
            <div className="col-span-2 rounded-lg bg-white px-3 py-2.5">
              <dt className="text-xs text-fixops-muted">위치명</dt>
              <dd className="mt-1 break-words font-semibold">
                {displayLocationName(selected)}
              </dd>
            </div>
            <div className="rounded-lg bg-white px-3 py-2.5">
              <dt className="text-xs text-fixops-muted">유형</dt>
              <dd className="mt-1 font-medium">
                {LOCATION_LABELS[selected.locationType]}
              </dd>
            </div>
            <div className="rounded-lg bg-white px-3 py-2.5">
              <dt className="text-xs text-fixops-muted">상태</dt>
              <dd className="mt-1">
                <StatusBadge status={selected.status} />
              </dd>
            </div>
            <div className="col-span-2 rounded-lg bg-white px-3 py-2.5">
              <dt className="text-xs text-fixops-muted">코드</dt>
              <dd className="mt-1 break-all font-medium">{selected.code}</dd>
            </div>
            <div className="col-span-2 rounded-lg bg-white px-3 py-2.5">
              <dt className="text-xs text-fixops-muted">상위 위치</dt>
              <dd className="mt-1 break-words">
                {parent ? displayLocationName(parent) : "—"}
              </dd>
            </div>
          </dl>
          {writable ? (
            <div className="flex flex-nowrap justify-center gap-2">
              <Button
                size="sm"
                className="whitespace-nowrap"
                variant="secondary"
                onClick={() => openLocationForm({ item: selected })}
              >
                위치 수정
              </Button>
              <Button
                size="sm"
                className="whitespace-nowrap"
                disabled={!allowedTypes(kind, selected).length}
                      onClick={() => openLocationForm({ parent: selected })}
              >
                하위 위치 추가
              </Button>
            </div>
          ) : (
            <Alert>현장 기술자는 위치 정보를 조회할 수 있습니다.</Alert>
          )}
        </>
      )}
    </>
  );
  return (
    <>
      {activeTab === "locations" && error && (
        <div className="mb-4">
          <Alert tone="error">{error}</Alert>
        </div>
      )}
      {/* 같은 조직·단지 범위에서 자산 요약, 위치, 설비 화면을 전환한다. */}
      <div
        role="group"
        aria-label="위치·설비 관리"
        className="mb-5 flex gap-2 border-b border-fixops-border"
      >
        <button
          type="button"
          aria-pressed={activeTab === "overview"}
          className={`border-b-2 px-4 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none ${activeTab === "overview" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
          onClick={() => setActiveTab("overview")}
        >
          자산 관리
        </button>
        <button
          type="button"
          aria-pressed={activeTab === "locations"}
          className={`border-b-2 px-4 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none ${activeTab === "locations" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
          onClick={() => setActiveTab("locations")}
        >
          위치 관리
        </button>
        <button
          type="button"
          aria-pressed={activeTab === "assets"}
          className={`border-b-2 px-4 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none ${activeTab === "assets" ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
          onClick={() => setActiveTab("assets")}
        >
          설비 관리
        </button>
      </div>
      {activeTab === "overview" ? (
        <div ref={tabMotionRef} className="relative min-w-0" id="asset-overview-panel" role="tabpanel">
          <AssetOverviewPanel
            organizationId={organizationId}
            complexId={complexId}
            locations={items}
            locationsLoading={loading}
            locationsError={error}
            onRefreshLocations={() => setRevision((v) => v + 1)}
            onOpenAssetHistory={openAssetHistory}
            role={role}
          />
        </div>
      ) : activeTab === "assets" ? (
        <div ref={tabMotionRef} className="relative min-w-0" id="asset-management-panel" role="tabpanel">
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
        <div ref={tabMotionRef} className="relative min-w-0" id="location-management-panel" role="tabpanel">
          {writable && kind === "BUILDING" && (
            <BuildingUnitImport
              organizationId={organizationId}
              complexId={complexId}
              complex={complex}
              locationsLoading={loading || rootCreating}
              locationsError={error}
              hasLocations={items.length > 0}
              roots={items.filter(
                (x) =>
                  x.locationType === "COMPLEX" &&
                  x.status === "ACTIVE" &&
                  x.parentId == null,
              )}
              onImported={() => setRevision((v) => v + 1)}
            />
          )}
          {kind === "BUILDING" ? (
            <Card className="grid content-start gap-4 p-6">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="font-bold">위치 관리</h2>
                <div className="flex flex-wrap gap-2">
                  <Button
                    variant="secondary"
                    disabled={loading || rootCreating || !!form}
                    onClick={() => {
                      setRevision((v) => v + 1);
                    }}
                  >
                    새로고침
                  </Button>
                  {writable && !hasBuildingRoot && (
                    <Button
                      disabled={loading || rootCreating || !!error || !!form}
                      onClick={() => openLocationForm({ parent: null })}
                    >
                      루트 위치 추가
                    </Button>
                  )}
                </div>
              </div>
              {rootCreating ? (
                <p role="status">단지 루트 위치 등록 중…</p>
              ) : loading ? (
                <p role="status">위치 목록 조회 중…</p>
              ) : items.length ? (
                /* 모바일은 상세 접기를 먼저 두고, PC에서는 동 목록 아래에 상세를 붙인다. */
                <div className="grid gap-5 md:items-start md:grid-cols-[minmax(220px,300px)_minmax(0,1fr)]">
                  <div className="grid content-start gap-4 md:col-start-1 md:row-start-1 md:flex md:flex-col">
                    <section
                      aria-label="위치 상세"
                      className="grid content-start gap-4 rounded-xl border border-fixops-border bg-fixops-background/60 p-4 text-center md:order-2"
                    >
                      <button
                        type="button"
                        className="flex w-full items-center justify-between font-bold md:hidden"
                        aria-expanded={mobileDetailsOpen}
                        onClick={() => setMobileDetailsOpen((open) => !open)}
                      >
                        <span>위치 상세</span>
                        <span
                          className={`inline-block transition-transform duration-200 ${mobileDetailsOpen ? "rotate-180" : ""}`}
                        >
                          ▾
                        </span>
                      </button>
                      <div
                        className={`${mobileDetailsOpen ? "grid" : "hidden"} content-start justify-items-center gap-4 md:grid`}
                      >
                        {locationDetails}
                      </div>
                    </section>
                    <section className="min-w-0 md:order-1">
                      <div className="mb-2 flex items-center justify-between gap-2">
                        <h3 className="text-sm font-semibold">위치 계층</h3>
                        <div
                          role="group"
                          aria-label="동 상태 필터"
                          className="inline-flex flex-wrap justify-end gap-1 rounded-xl border border-fixops-border bg-white p-1"
                        >
                          {[
                            {
                              value: "ALL",
                              label: "전체",
                              count: buildingCount,
                            },
                            {
                              value: "ACTIVE",
                              label: "활성",
                              count: buildings.filter(
                                (item) => item.status === "ACTIVE",
                              ).length,
                            },
                            {
                              value: "INACTIVE",
                              label: "비활성",
                              count: buildings.filter(
                                (item) => item.status === "INACTIVE",
                              ).length,
                            },
                          ].map((filter) => (
                            <button
                              key={filter.value}
                              type="button"
                              aria-pressed={
                                buildingStatusFilter === filter.value
                              }
                              onClick={() =>
                                filterBuildingsByStatus(filter.value)
                              }
                              className={`whitespace-nowrap rounded-lg px-2 py-1.5 !text-[13px] font-medium transition-colors ${buildingStatusFilter === filter.value ? "bg-fixops-primary text-white shadow-sm" : "text-fixops-muted hover:bg-fixops-background hover:text-fixops-text"}`}
                            >
                              {filter.label}{" "}
                              <span
                                className={
                                  buildingStatusFilter === filter.value
                                    ? "text-white/80"
                                    : "text-fixops-muted"
                                }
                              >
                                {filter.count}
                              </span>
                            </button>
                          ))}
                        </div>
                      </div>
                      {/* 계층은 펼친 내용만큼 자라고, 길어지면 계층 안에서 스크롤한다. */}
                      <div className="max-h-[34vh] overflow-y-auto rounded-lg border border-fixops-border p-2 md:max-h-[34vh]">
                        <LocationTree
                          items={items}
                          selectedId={selectedId}
                          onSelect={setSelectedId}
                          separateUnits
                          buildingStatusFilter={buildingStatusFilter}
                        />
                      </div>
                    </section>
                  </div>
                  <section
                    aria-label="선택한 동의 세대"
                    className="min-w-0 rounded-xl border border-fixops-border bg-fixops-background/60 p-4 md:col-start-2 md:row-start-1"
                  >
                    {!activeBuilding ? (
                      <div className="grid min-h-40 place-content-center justify-items-center rounded-lg border border-dashed border-fixops-border bg-white p-4 text-center">
                        <span className="mb-2 text-2xl text-fixops-muted">
                          ⌂
                        </span>
                        <h3 className="text-sm font-semibold">세대 목록</h3>
                        <p className="mt-1 text-sm text-fixops-muted">
                          동을 선택하면 해당 세대가 여기에 표시됩니다.
                        </p>
                      </div>
                    ) : (
                      <>
                        <div className="mb-3 flex items-start justify-between gap-3">
                          <div>
                            <p className="text-xs font-medium text-fixops-muted">
                              선택한 동
                            </p>
                            <h3 className="mt-0.5 text-lg font-bold">
                              {displayBuildingName(activeBuilding)}
                            </h3>
                          </div>
                          <span className="shrink-0 rounded-full bg-blue-100 px-2.5 py-1 text-xs font-semibold text-fixops-primary">
                            {buildingUnits.length}세대
                          </span>
                        </div>
                        {buildingUnits.length ? (
                          <>
                            <form
                              className="mb-3 grid grid-cols-[minmax(0,1fr)_auto] items-end gap-2 rounded-lg border border-fixops-border bg-white p-3"
                              onSubmit={(event) => {
                                event.preventDefault();
                                setAppliedUnitSearch(unitSearch.trim());
                              }}
                            >
                              <Field
                                label="세대 검색"
                                placeholder="호수 또는 코드"
                                value={unitSearch}
                                onChange={(event) =>
                                  setUnitSearch(event.target.value)
                                }
                              />
                              <Button type="submit">검색</Button>
                            </form>
                            <div
                              role="group"
                              aria-label="세대 상태 필터"
                              className="mb-3 flex flex-wrap justify-end pr-2"
                            >
                              <div className="inline-flex flex-wrap gap-1 rounded-xl border border-fixops-border bg-white p-1">
                                {[
                                  {
                                    value: "ALL",
                                    label: "전체",
                                    count: buildingUnits.length,
                                  },
                                  {
                                    value: "ACTIVE",
                                    label: "활성",
                                    count: buildingUnits.filter(
                                      (unit) => unit.status === "ACTIVE",
                                    ).length,
                                  },
                                  {
                                    value: "INACTIVE",
                                    label: "비활성",
                                    count: buildingUnits.filter(
                                      (unit) => unit.status === "INACTIVE",
                                    ).length,
                                  },
                                ].map((filter) => (
                                  <button
                                    key={filter.value}
                                    type="button"
                                    aria-pressed={
                                      unitStatusFilter === filter.value
                                    }
                                    onClick={() =>
                                      setUnitStatusFilter(filter.value)
                                    }
                                    className={`whitespace-nowrap rounded-lg px-3 py-1.5 !text-[13px] font-medium transition-colors ${unitStatusFilter === filter.value ? "bg-fixops-primary text-white shadow-sm" : "text-fixops-muted hover:bg-fixops-background hover:text-fixops-text"}`}
                                  >
                                    {filter.label}{" "}
                                    <span
                                      className={
                                        unitStatusFilter === filter.value
                                          ? "text-white/80"
                                          : "text-fixops-muted"
                                      }
                                    >
                                      {filter.count}
                                    </span>
                                  </button>
                                ))}
                              </div>
                            </div>
                            {matchingBuildingUnits.length ? (
                              <ul className="max-h-72 divide-y divide-fixops-border overflow-y-auto rounded-lg border border-fixops-border bg-white md:max-h-[55vh]">
                                {matchingBuildingUnits.map((unit) => (
                                  <li key={unit.id}>
                                    <button
                                      type="button"
                                      aria-pressed={
                                        String(selectedId) === String(unit.id)
                                      }
                                      className={`flex w-full items-center justify-between gap-3 px-3 py-2.5 text-left transition-colors ${String(selectedId) === String(unit.id) ? "bg-blue-50" : "hover:bg-fixops-background"}`}
                                      onClick={() => setSelectedId(unit.id)}
                                    >
                                      <span className="min-w-0">
                                        <span className="block break-words text-sm font-semibold">
                                          {displayLocationName(unit)}
                                        </span>
                                        <span className="text-xs text-fixops-muted">
                                          {LOCATION_LABELS[unit.locationType]} ·{" "}
                                          {unit.code}
                                        </span>
                                      </span>
                                      <StatusBadge status={unit.status} />
                                    </button>
                                  </li>
                                ))}
                              </ul>
                            ) : (
                              <div className="rounded-lg border border-dashed border-fixops-border bg-white px-4 py-8 text-center">
                                <p className="text-sm font-semibold">
                                  검색 결과가 없습니다.
                                </p>
                                <p className="mt-1 text-xs text-fixops-muted">
                                  호수나 위치 코드를 다시 확인해 주세요.
                                </p>
                              </div>
                            )}
                          </>
                        ) : (
                          <div className="rounded-lg border border-dashed border-fixops-border bg-white px-4 py-8 text-center">
                            <p className="text-sm text-fixops-muted">
                              등록된 세대가 없습니다.
                            </p>
                          </div>
                        )}
                      </>
                    )}
                  </section>
                </div>
              ) : (
                <>
                  {!error && (
                    <p className="text-sm text-fixops-muted">
                      등록된 위치가 없습니다.
                    </p>
                  )}
                  <section
                    aria-label="위치 상세"
                    className="grid content-start gap-4 border-t border-fixops-border pt-4"
                  >
                    {locationDetails}
                  </section>
                </>
              )}
            </Card>
          ) : (
            <div className="grid gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(260px,300px)]">
              <Card className="grid content-start gap-4 p-6">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h2 className="font-bold">위치 계층</h2>
                  <div className="flex flex-wrap gap-2">
                    <Button
                      variant="secondary"
                      disabled={loading || !!form}
                      onClick={() => {
                        setRevision((v) => v + 1);
                      }}
                    >
                      새로고침
                    </Button>
                    {writable && (
                      <Button
                        disabled={loading || !!error || !!form}
                        onClick={() => openLocationForm({ parent: null })}
                      >
                        루트 위치 추가
                      </Button>
                    )}
                  </div>
                </div>
                {loading ? (
                  <p role="status">위치 목록 조회 중…</p>
                ) : items.length ? (
                  <LocationTree
                    items={items}
                    selectedId={selectedId}
                    onSelect={setSelectedId}
                  />
                ) : (
                  !error && (
                    <p className="text-sm text-fixops-muted">
                      등록된 위치가 없습니다.
                    </p>
                  )
                )}
              </Card>
              <Card className="grid content-start gap-4 p-6">
                <h2 className="font-bold">위치 상세</h2>
                {locationDetails}
              </Card>
            </div>
          )}
          {form && writable && (
            <LocationFormModal
              open={formOpen}
              kind={kind}
              complex={complex}
              parent={form.parent}
              item={form.item}
              onClose={() => setFormOpen(false)}
              onExited={() => setForm(null)}
              onSave={save}
            />
          )}
        </div>
      )}
    </>
  );
}
export default function LocationManagementPage() {
  const scope = useOrganization();
  const {
    activeOrganizationId,
    activeOrganizationKind,
    activeComplexId,
    activeRole,
    complexes,
  } = scope;
  const building = activeOrganizationKind === "BUILDING";
  const complex = complexes.find(
    (x) => String(x.id) === String(activeComplexId),
  );
  const valid =
    activeOrganizationId != null &&
    (activeOrganizationKind === "FACTORY" ||
      (building &&
        complex &&
        ["ADMIN", "TECHNICIAN"].includes(complex.access_scope)));
  const writable =
    activeRole === "ADMIN" &&
    (!building || complex?.access_scope === "ADMIN") &&
    allowsAdminOperation(scope, "LOCATION_WRITE");
  const assetWritable =
    activeRole === "ADMIN" &&
    (!building || complex?.access_scope === "ADMIN") &&
    allowsAdminOperation(scope, "ASSET_WRITE");
  return (
    <>
      <PageHeader
        title="위치·설비 관리"
        description="위치 계층을 구성하고, 각 위치에 설치된 설비를 등록·관리합니다."
      />
      {!valid ? (
        <Alert>접근 권한이 있는 업무 조직 및 단지를 선택해 주세요.</Alert>
      ) : (
        <Workspace
          key={JSON.stringify([
            activeOrganizationId,
            building ? activeComplexId : null,
            activeRole,
            writable,
            assetWritable,
          ])}
          organizationId={activeOrganizationId}
          complexId={building ? activeComplexId : null}
          kind={activeOrganizationKind}
          role={activeRole}
          writable={writable}
          assetWritable={assetWritable}
          complex={complex}
        />
      )}
    </>
  );
}
