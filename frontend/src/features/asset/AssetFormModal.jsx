import { useEffect, useMemo, useRef, useState } from "react";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { listAssetCategories } from "./assetApi";
import { flattenLocations, locationForest, locationPathMap } from "./locationRules";

export default function AssetFormModal({
  organizationId,
  complexId,
  kind,
  siteCode,
  asset,
  locations,
  onClose,
  onSave,
}) {
  const [categories, setCategories] = useState([]);
  const [categoriesLoading, setCategoriesLoading] = useState(!asset);
  const [categoriesError, setCategoriesError] = useState("");
  const [locationId, setLocationId] = useState(asset ? String(asset.locationId) : "");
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
    if (!asset && (!locationId || !categoryId || !activeLocations.length)) return;
    pending.current = true;
    setBusy(true);
    setError("");
    try {
      await onSave(asset
        ? { name: name.trim(), description: description.trim(), status }
        : {
            locationId: Number(locationId),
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

  const selectedLocationPath = locationPaths.get(String(asset?.locationId));
  const selectedCategory = categories.find(category => String(category.id) === categoryId);
  const selectedLocation = locations.find(location => String(location.id) === locationId);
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
      open
      title={asset ? "설비 수정" : "설비 등록"}
      description={`${kind === "BUILDING" ? "공동주택" : "공장"} 설비 · ${modalDescription}`}
      onClose={() => { if (!pending.current) onClose(); }}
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
            <Field label="설비코드" value={selectedCategory ? `${codePrefix}-${selectedCategory.code}-자동순번` : "카테고리 선택 후 자동 생성"} disabled readOnly />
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
              {categories.map(category => <option key={category.id} value={String(category.id)}>{category.name} ({category.code})</option>)}
            </Field>
            {categoriesError && <Alert tone="error">카테고리를 불러오지 못했습니다. {categoriesError}</Alert>}
            {!categoriesLoading && !categoriesError && !categories.length && (
              <Alert tone="error">이 조직 유형에 등록된 설비 카테고리가 없습니다.</Alert>
            )}
            <Field
              label="설치 위치 (필수)"
              as="select" searchable
              value={locationId}
              required
              disabled={busy || !activeLocations.length}
              hint="필수 · 등록 후에는 변경할 수 없으니 신중히 선택해 주세요."
              onChange={event => setLocationId(event.target.value)}
            >
              <option value="">설치 위치 선택</option>
              {locationOptions.map(location => (
                <option key={location.id} value={String(location.id)}>
                  {locationPaths.get(String(location.id)) || location.name} ({location.code})
                </option>
              ))}
            </Field>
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
            disabled={busy || !name.trim() || (!asset && (!locationId || !categoryId || categoriesLoading || !!categoriesError || !categories.length || !activeLocations.length))}
          >
            {busy ? "저장 중…" : "저장"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
