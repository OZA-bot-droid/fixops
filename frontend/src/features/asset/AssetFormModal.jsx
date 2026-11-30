import { useEffect, useRef, useState } from "react";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { listAssetCategories } from "./assetApi";
import { flattenLocations, LOCATION_LABELS, locationForest } from "./locationRules";

export default function AssetFormModal({
  organizationId,
  complexId,
  kind,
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
  const [assetCode, setAssetCode] = useState(asset?.assetCode || "");
  const [name, setName] = useState(asset?.name || "");
  const [description, setDescription] = useState(asset?.description || "");
  const [status, setStatus] = useState(asset?.status || "ACTIVE");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef(false);
  const activeLocations = locations.filter(location => location.status === "ACTIVE");
  const locationOptions = flattenLocations(locationForest(activeLocations));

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
    if (!asset && (!assetCode.trim() || !locationId || !categoryId || !activeLocations.length)) return;
    pending.current = true;
    setBusy(true);
    setError("");
    try {
      await onSave(asset
        ? { name: name.trim(), description: description.trim(), status }
        : {
            locationId: Number(locationId),
            categoryId: Number(categoryId),
            assetCode: assetCode.trim(),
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

  const selectedLocation = locations.find(location => String(location.id) === String(asset?.locationId));

  return (
    <Modal
      open
      title={asset ? "설비 수정" : "설비 등록"}
      description={asset ? asset.assetCode : kind === "BUILDING" ? "공동주택 설비" : "공장 설비"}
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
              value={selectedLocation ? `${LOCATION_LABELS[selectedLocation.locationType] || selectedLocation.locationType} · ${selectedLocation.name}` : `위치 #${asset.locationId}`}
              disabled
              readOnly
            />
          </>
        ) : (
          <>
            <Field
              label="설비코드"
              value={assetCode}
              maxLength={100}
              required
              disabled={busy}
              onChange={event => setAssetCode(event.target.value)}
            />
            <Field
              label="카테고리"
              as="select"
              value={categoryId}
              required
              disabled={busy || categoriesLoading || !!categoriesError || !categories.length}
              onChange={event => setCategoryId(event.target.value)}
            >
              <option value="">{categoriesLoading ? "카테고리 조회 중…" : "카테고리 선택"}</option>
              {categories.map(category => <option key={category.id} value={String(category.id)}>{category.name}</option>)}
            </Field>
            {categoriesError && <Alert tone="error">카테고리를 불러오지 못했습니다. {categoriesError}</Alert>}
            {!categoriesLoading && !categoriesError && !categories.length && (
              <Alert tone="error">이 조직 유형에 등록된 설비 카테고리가 없습니다.</Alert>
            )}
            <Field
              label="설치 위치"
              as="select"
              value={locationId}
              required
              disabled={busy || !activeLocations.length}
              onChange={event => setLocationId(event.target.value)}
            >
              <option value="">설치 위치 선택</option>
              {locationOptions.map(location => (
                <option key={location.id} value={String(location.id)}>
                  {"\u00a0\u00a0".repeat(Math.max(0, location.depth - 1))}{LOCATION_LABELS[location.locationType] || location.locationType} · {location.name} ({location.code})
                </option>
              ))}
            </Field>
            {!activeLocations.length && <Alert>설비를 등록하려면 먼저 활성 위치를 등록해 주세요.</Alert>}
          </>
        )}
        <Field
          label="설비명"
          value={name}
          maxLength={200}
          required
          disabled={busy}
          onChange={event => setName(event.target.value)}
        />
        <Field
          label="설명"
          as="textarea"
          value={description}
          maxLength={2000}
          disabled={busy}
          onChange={event => setDescription(event.target.value)}
        />
        {asset && (
          <>
            <Field label="상태" as="select" value={status} disabled={busy} onChange={event => setStatus(event.target.value)}>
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
            disabled={busy || !name.trim() || (!asset && (!assetCode.trim() || !locationId || !categoryId || categoriesLoading || !!categoriesError || !categories.length || !activeLocations.length))}
          >
            {busy ? "저장 중…" : "저장"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
