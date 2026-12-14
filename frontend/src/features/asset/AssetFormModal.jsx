import { useEffect, useMemo, useRef, useState } from "react";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { listAssetCategories } from "./assetApi";
import { flattenLocations, locationForest, locationPathMap, LOCATION_LABELS } from "./locationRules";

// 주민 신고에서 사용하는 집 내부 수리 유형을 거주시설 구역에 모은다.
const USER_REPORT_CATEGORY_NAMES = new Set([
  "배관·누수",
  "욕실·배수",
  "난방",
  "전기",
  "문·창문",
  "기타",
]);

// 위치 코드는 괄호나 계층 구분 기호 없이 입력해도 찾을 수 있게 정규화한다.
const normalizeLocationSearch = value => String(value ?? "")
  .normalize("NFKC")
  .toLocaleLowerCase("ko-KR")
  .replace(/[\s\p{P}\p{S}]/gu, "");

export default function AssetFormModal({
  open,
  organizationId,
  complexId,
  kind,
  siteCode,
  asset,
  locations,
  onClose,
  onExited,
  onSave,
}) {
  const [categories, setCategories] = useState([]);
  const [categoriesLoading, setCategoriesLoading] = useState(!asset);
  const [categoriesError, setCategoriesError] = useState("");
  const [locationIds, setLocationIds] = useState([]);
  const [locationSearch, setLocationSearch] = useState("");
  const [locationSearchDraft, setLocationSearchDraft] = useState("");
  const [categoryId, setCategoryId] = useState(asset ? String(asset.categoryId) : "");
  const [name, setName] = useState(asset?.name || "");
  const [description, setDescription] = useState(asset?.description || "");
  const [status, setStatus] = useState(asset?.status || "ACTIVE");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef(false);
  const activeLocations = locations.filter(location => location.status === "ACTIVE");
  const locationOptions = flattenLocations(locationForest(activeLocations));
  const locationPaths = useMemo(() => locationPathMap(locations), [locations]);
  const filteredLocationOptions = useMemo(() => {
    const query = normalizeLocationSearch(locationSearch);
    if (!query) return locationOptions;
    return locationOptions.filter(location => [location.name, location.code,
      locationPaths.get(String(location.id))].some(value => normalizeLocationSearch(value).includes(query)));
  }, [locationOptions, locationPaths, locationSearch]);
  const visibleLocationIds = filteredLocationOptions.map(location => String(location.id));
  const visibleBuildingIds = filteredLocationOptions
    .filter(location => location.locationType === "BUILDING")
    .map(location => String(location.id));
  const allVisibleLocationsSelected = visibleLocationIds.length > 0
    && visibleLocationIds.every(id => locationIds.includes(id));
  const allVisibleBuildingsSelected = visibleBuildingIds.length > 0
    && visibleBuildingIds.every(id => locationIds.includes(id));

  function toggleLocation(id) {
    setLocationIds(current => current.includes(id)
      ? current.filter(selectedId => selectedId !== id)
      : [...current, id]);
  }

  function toggleVisibleLocations() {
    const visible = new Set(visibleLocationIds);
    setLocationIds(current => allVisibleLocationsSelected
      ? current.filter(id => !visible.has(id))
      : [...new Set([...current, ...visibleLocationIds])]);
  }

  function toggleVisibleBuildings() {
    const visible = new Set(visibleBuildingIds);
    setLocationIds(current => allVisibleBuildingsSelected
      ? current.filter(id => !visible.has(id))
      : [...new Set([...current, ...visibleBuildingIds])]);
  }

  useEffect(() => {
    if (asset) return undefined;
    const controller = new AbortController();
    setCategoriesLoading(true);
    setCategoriesError("");
    listAssetCategories(organizationId, kind, complexId, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setCategories(data);
      })
      .catch(e => {
        if (!controller.signal.aborted) setCategoriesError(explainError(e));
      })
      .finally(() => {
        if (!controller.signal.aborted) setCategoriesLoading(false);
      });
    return () => controller.abort();
  }, [asset, organizationId, complexId, kind]);

  async function submit(event) {
    event.preventDefault();
    if (pending.current || !name.trim()) return;
    if (!asset && (!locationIds.length || !categoryId || !activeLocations.length)) return;
    pending.current = true;
    setBusy(true);
    setError("");
    try {
      await onSave(asset
        ? { name: name.trim(), description: description.trim(), status }
        : {
            locationIds: locationIds.map(Number),
            categoryId: Number(categoryId),
            siteCode: siteCode || null,
            name: name.trim(),
            description: description.trim(),
          });
      onClose();
    } catch (e) {
      setError(explainError(e));
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }

  const regularCategories = categories
    .filter(category => !USER_REPORT_CATEGORY_NAMES.has(category.name))
    .sort((left, right) => left.name.localeCompare(right.name, "ko"));
  const userReportCategories = categories
    .filter(category => USER_REPORT_CATEGORY_NAMES.has(category.name) && category.name !== "기타")
    .sort((left, right) => left.name.localeCompare(right.name, "ko"));
  const otherUserCategory = categories.find(category => category.name === "기타");
  const selectedLocationPath = locationPaths.get(String(asset?.locationId));
  const selectedCategory = categories.find(category => String(category.id) === categoryId);
  const selectedLocation = locations.find(location => String(location.id) === locationIds[0]);
  let factoryRoot = selectedLocation;
  while (factoryRoot?.parentId != null) {
    factoryRoot = locations.find(location => String(location.id) === String(factoryRoot.parentId));
  }
  const codePrefix = kind === "BUILDING"
    ? (siteCode || `C${complexId}`)
    : (factoryRoot?.businessRegistrationNumber || "사업자등록번호 미등록");
  const modalDescription = asset
    ? `${asset.assetCode} · 설비명·상세 위치와 운영 상태를 관리합니다.`
    : "카테고리와 설치 위치를 선택해 설비를 등록합니다. 설비코드는 저장 시 자동 부여됩니다.";

  return (
    <Modal
      open={open}
      title={asset ? "설비 수정" : "설비 등록"}
      description={`${kind === "BUILDING" ? "공동주택" : "공장"} 설비 · ${modalDescription}`}
      onClose={() => { if (!pending.current) onClose(); }}
      onExited={onExited}
    >
      <form className="grid gap-4" onSubmit={submit}>
        {asset ? (
          <>
            {/* 수정 API는 설비코드·카테고리·설치 위치 변경을 받지 않아 읽기 전용으로 표시한다. */}
            <Field label="설비코드" value={asset.assetCode} disabled readOnly />
            <Field label="카테고리" value={asset.categoryName || "—"} disabled readOnly />
            <Field
              label="설치 위치"
              value={selectedLocationPath || `위치 #${asset.locationId}`}
              disabled
              readOnly
            />
          </>
        ) : (
          <>
            {/* 번호는 저장 시 서버가 원자적으로 발급하므로 사용자가 직접 입력하지 않는다. */}
            <Field label="설비코드" value={selectedCategory ? `${codePrefix}-${selectedCategory.code}-위치별 자동 순번` : "카테고리 선택 후 자동 생성"} disabled readOnly />
            <Field
              label="카테고리 (필수)"
              as="select"
              value={categoryId}
              required
              disabled={busy || categoriesLoading || !!categoriesError || !categories.length}
              hint="필수 · 등록 후에는 변경할 수 없으니 신중히 선택해 주세요."
              onChange={event => setCategoryId(event.target.value)}
            >
              <option value="">{categoriesLoading ? "카테고리 조회 중…" : "카테고리 선택"}</option>
              {kind === "BUILDING" ? (
                <>
                  {/* optgroup은 공통 SelectField를 브라우저 기본 선택창으로 전환하므로, 비활성 구분 행으로 그룹을 표시한다. */}
                  <option value="__apartment_facilities" disabled>-- 아파트시설 --</option>
                  {regularCategories.map(category => <option key={category.id} value={String(category.id)}>{category.name} ({category.code})</option>)}
                  <option value="__residential_facilities" disabled>-- 거주시설 --</option>
                  {userReportCategories.map(category => <option key={category.id} value={String(category.id)}>{category.name} ({category.code})</option>)}
                  {otherUserCategory && <option value={String(otherUserCategory.id)}>{otherUserCategory.name} ({otherUserCategory.code})</option>}
                </>
              ) : categories
                .slice()
                .sort((left, right) => left.name.localeCompare(right.name, "ko"))
                .map(category => <option key={category.id} value={String(category.id)}>{category.name} ({category.code})</option>)}
            </Field>
            {categoriesError && <Alert tone="error">카테고리를 불러오지 못했습니다. {categoriesError}</Alert>}
            {!categoriesLoading && !categoriesError && !categories.length && (
              <Alert tone="error">이 조직 유형에 등록된 설비 카테고리가 없습니다.</Alert>
            )}
            <div className="grid gap-2">
              <div>
                <p className="text-[13px] font-semibold">설치 위치 (필수 · 복수 선택)</p>
                <p className="mt-1 text-xs text-fixops-muted">선택한 각 위치에 같은 카테고리와 설비명으로 등록됩니다.</p>
                <p className="mt-1 text-xs text-fixops-muted">검색 후 체크하면 현재 검색 결과 범위에서 선택합니다.</p>
              </div>
              <div className="flex flex-wrap items-end gap-2">
                <div className="min-w-[200px] flex-1">
                  <Field
                    label="위치 검색"
                    placeholder="위치명이나 코드를 입력하세요"
                    value={locationSearchDraft}
                    disabled={busy || !activeLocations.length}
                    onKeyDown={event => {
                      if (event.key === "Enter") {
                        event.preventDefault();
                        setLocationSearch(locationSearchDraft);
                      }
                    }}
                    onChange={event => setLocationSearchDraft(event.target.value)}
                  />
                </div>
                <Button type="button" className="!min-h-[46px]" disabled={busy} onClick={() => setLocationSearch(locationSearchDraft)}>검색</Button>
              </div>
              <div className="flex flex-wrap items-center gap-x-5 gap-y-1">
                {kind === "BUILDING" && <label className="flex min-h-9 cursor-pointer items-center gap-2 text-sm">
                  <input type="checkbox" checked={allVisibleBuildingsSelected} disabled={busy || !visibleBuildingIds.length} onChange={toggleVisibleBuildings} />
                  전체 동 선택
                </label>}
                <label className="flex min-h-9 cursor-pointer items-center gap-2 text-sm">
                  <input type="checkbox" checked={allVisibleLocationsSelected} disabled={busy || !visibleLocationIds.length} onChange={toggleVisibleLocations} />
                  전체 선택
                </label>
              </div>
              <span className="text-xs text-fixops-muted">{locationIds.length}개 위치 선택</span>
              <div className="max-h-56 overflow-y-auto rounded-xl border border-fixops-border p-2">
                {filteredLocationOptions.length ? filteredLocationOptions.map(location => {
                  const id = String(location.id);
                  return <label key={id} className="flex cursor-pointer items-start gap-2 rounded-lg px-2 py-2 text-sm hover:bg-fixops-background">
                    <input type="checkbox" className="mt-0.5" checked={locationIds.includes(id)} disabled={busy} onChange={() => toggleLocation(id)} />
                    <span className="min-w-0">
                      <span className="block break-words">{locationPaths.get(id) || location.name}</span>
                      <span className="mt-0.5 block text-xs text-fixops-muted">{LOCATION_LABELS[location.locationType] || location.locationType} · {location.code}</span>
                    </span>
                  </label>;
                }) : <p className="px-2 py-4 text-center text-sm text-fixops-muted">검색 결과가 없습니다.</p>}
              </div>
            </div>
            {!activeLocations.length && <Alert>설비를 등록하려면 먼저 활성 위치를 등록해 주세요.</Alert>}
          </>
        )}
        <Field
          label="설비명 (필수)"
          value={name}
          maxLength={20}
          hint={`필수 · 최대 20자 · ${name.length}/20자`}
          required
          disabled={busy}
          onChange={event => setName(event.target.value)}
        />
        <Field
          label="상세 위치 (선택)"
          value={description}
          maxLength={30}
          hint={`선택 · 최대 30자 · ${description.length}/30자`}
          disabled={busy}
          onChange={event => setDescription(event.target.value)}
        />
        {asset && (
          <>
            <Field label="상태 (필수)" as="select" value={status} disabled={busy} onChange={event => setStatus(event.target.value)}>
              <option value="ACTIVE">활성</option>
              <option value="INACTIVE">비활성</option>
            </Field>
            {status === "INACTIVE" && <Alert>비활성화해도 설비 데이터와 이력은 삭제되지 않습니다.</Alert>}
          </>
        )}
        {error && <Alert tone="error">{error}</Alert>}
        <div className="flex justify-end gap-2">
          <Button variant="secondary" disabled={busy} onClick={onClose}>취소</Button>
          <Button
            type="submit"
            disabled={busy || !name.trim() || (!asset && (!locationIds.length || !categoryId || categoriesLoading || !!categoriesError || !categories.length || !activeLocations.length))}
          >
            {busy ? "등록 중…" : asset ? "저장" : locationIds.length ? `${locationIds.length}개 설비 등록` : "설비 등록"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
