import { useToast } from "../../../components/ui/ToastProvider";
import { useOrganization } from "../../member/OrganizationProvider";
import { requestCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useEffect, useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import { createPartRequest, inventoryErrorMessage, listPartRequestsPage, listParts } from "../inventoryApi";
import { Pagination, ReceivedNote, RequestBadge, Table, formatTime, receivedQuantityText } from "../inventoryUi";
import { ImagePicker, RequestImageThumbs } from "../inventoryImages";
import useLoad, { usePage } from "./useLoad";

/**
 * TECHNICIAN · 부품 요청
 *   재고가 없거나 부족한 부품을 관리자에게 요청한다.
 *   - 등록된 부품: 목록에서 고른다 (partId 로 요청)
 *   - 목록에 없는 새 부품: 부품명·SKU·분류·단위·안전 재고를 직접 입력한다 (관리자가 등록할 때 그대로 채워짐)
 *   등록된 부품을 고르면 SKU·분류·단위는 부품 정보로 자동 표시된다 (수정 불가)
 *   안전 재고는 등록된 부품도 바꿔서 "변경 제안"으로 보낼 수 있다 (2026-12-02). 관리자가 입고할 때 확인하고 저장한다
 *   "부품 사용" 탭의 [요청] 버튼으로 오면 부품·수량이 미리 채워진다 (prefill).
 *   사진은 요청할 때만 1장 첨부한다 (보내기 전에 화면에서 줄임). 보낸 뒤에는 바꿀 수 없다.
 *   ✅ POST·GET /inventory/part-requests (D12)
 *   내 요청 내역: PC·태블릿(768px 이상)은 표. 좁은 화면에서는 아코디언 (2026-12-07)
 *     접힌 줄 : 부품명 · 요청 시각 · 상태 배지 / 펼치면 수량 · 사유(사진) · 입고 완료 · 반려 사유
 */
const NEW_PART = "__new__";
// 내 요청 내역 한 쪽 개수 (2026-12-07, 원래 20)
const REQUESTS_PER_PAGE = 7;

export default function PartRequestTab({ prefill }) {
  const caps=requestCapabilities(useOrganization());
  const parts = useLoad((signal) => caps.write && caps.partRead ? listParts({ status: "ACTIVE", size: 100 }, signal) : Promise.resolve(null), [caps.write,caps.partRead]);
  const [form, setForm] = useState({
    partId: caps.partRead ? (prefill?.partId ? String(prefill.partId) : "") : NEW_PART,
    newPartName: "", sku: "", category: null, unit: "EA", safetyStock: null,   // null: 지금 값 그대로 (새 부품이면 0·빈칸)
    quantity: prefill?.quantity ?? 1,
    workOrderId: "",
    reason: "",
  });
  const [images, setImages] = useState([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const { notify } = useToast();
  const [notice, setNotice] = useState(0);
  const [page, setPage, fixEmpty] = usePage(notice, REQUESTS_PER_PAGE);   // 새로 요청하면 1쪽(최신)으로
  const requests = useLoad((signal) => caps.technician && caps.read ? listPartRequestsPage({ page, size: REQUESTS_PER_PAGE }, signal) : Promise.resolve(null), [notice, page,caps.technician,caps.read]);
  useEffect(() => fixEmpty(requests.data), [requests.data, fixEmpty]);
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));
  const list = parts.data?.content || [];
  const selected = list.find((p) => String(p.id) === form.partId);
  // 부품을 바꾸면 안전 재고·분류 입력도 그 부품의 지금 값으로 돌아간다
  const pickPart = (e) => setForm((f) => ({ ...f, partId: e.target.value, safetyStock: null, category: e.target.value === NEW_PART ? "" : null }));   // 새 부품은 빈칸부터, 등록된 부품은 그 부품의 지금 분류
  const safetyValue = form.safetyStock ?? (selected ? selected.safetyStock : 0);
  const safetyProposed = selected != null && form.safetyStock !== null && form.safetyStock !== "" && Number(form.safetyStock) !== selected.safetyStock;
  // 분류 (2026-12-04): 등록된 부품도 바꾸면 "변경 제안". null 이면 지금 값을 보여 준다
  const categoryValue = selected ? (form.category ?? selected.category ?? "") : (form.category ?? "");
  const categoryProposed = selected != null && form.category !== null && form.category.trim() !== (selected.category || "");
  const qty = Number(form.quantity);
  const infoOnly = selected != null && qty === 0;   // 수량 0: 부품 없이 안전 재고·분류·사진 변경만 요청

  async function submit(e) {
    e.preventDefault();
    setError("");
    if (!caps.write || (!caps.partRead && form.partId !== NEW_PART)) return setError("부품 요청 등록 권한이 없습니다.");
    const isNew = form.partId === NEW_PART;
    const partName = isNew ? form.newPartName.trim() : selected ? `${selected.sku} · ${selected.name}` : "";
    if (!partName || !Number.isInteger(qty) || qty < 0) return setError("부품과 수량을 확인해 주세요.");
    if (isNew && qty < 1) return setError("새 부품은 수량을 1개 이상 요청해 주세요.");
    if (infoOnly && !safetyProposed && !categoryProposed && images.length === 0)
      return setError("수량이 0이면 안전 재고·분류·사진 중 하나는 바꿔서 요청해 주세요.");
    if (isNew && !form.sku.trim()) return setError("새 부품은 부품 코드(SKU)를 입력해 주세요.");
    if (isNew && list.some((p) => p.sku.toLowerCase() === form.sku.trim().toLowerCase())) return setError("이미 등록된 SKU 입니다. 목록에서 선택해 주세요.");
    if (safetyValue === "" || !Number.isInteger(Number(safetyValue)) || Number(safetyValue) < 0) return setError("안전 재고는 0 이상의 정수로 입력해 주세요.");
    setSaving(true);
    try {
      const info = isNew
        ? { sku: form.sku.trim(), category: (form.category ?? "").trim() || undefined, unit: form.unit.trim() || undefined, safetyStock: Number(safetyValue) || 0 }
        : { safetyStock: safetyProposed ? Number(form.safetyStock) : undefined,     // 등록된 부품: 바꿨을 때만 제안으로 보낸다
            category: categoryProposed ? form.category.trim() : undefined };
      await createPartRequest({ partId: isNew ? null : selected.id, partName, ...info, quantity: qty,
        workOrderId: form.workOrderId ? Number(form.workOrderId) : undefined, reason: form.reason || undefined, images });
      const proposals = [
        safetyProposed && `안전 재고 ${selected.safetyStock} → ${Number(form.safetyStock)}`,
        categoryProposed && `분류 ${selected.category || "없음"} → ${form.category.trim() || "없음"}`,
        selected && images.length > 0 && "사진",
      ].filter(Boolean).join(", ");
      notify(infoOnly
        ? `${partName} 정보 변경을 요청했습니다 (${proposals}). 관리자가 승인하면 반영됩니다.`
        : `${partName} ${qty}개를 요청했습니다.${proposals && !isNew ? ` (${proposals} 변경 제안)` : ""}`, { tone: "success" });
      setNotice(value => value + 1);
      setForm({ partId: caps.partRead ? "" : NEW_PART, newPartName: "", sku: "", category: null, unit: "EA", safetyStock: null, quantity: 1, workOrderId: "", reason: "" });
      setImages([]);
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  const [openIds, setOpenIds] = useState(() => new Set());   // 좁은 화면에서 펼친 요청 (requestId)
  const columns = [
    { key: "requestedAt", label: "요청 시각", render: (r) => formatTime(r.requestedAt) },
    { key: "partName", label: "부품", render: (r) => <div className="font-semibold">{r.partName}<ReactivateTag request={r} /></div> },
    { key: "quantity", label: "수량", render: (r) => (r.requestType === "REACTIVATE" ? "—" : r.quantity === 0 ? "정보 변경" : r.quantity) },
    { key: "reason", label: "사유", render: (r) => <div>{r.reason || "—"}<RequestImageThumbs request={r} /></div> },
    { key: "status", label: "상태", render: (r) => <div><RequestBadge status={r.displayStatus} /><ReceivedNote request={r} />{r.rejectReason && <p className="mt-1 text-[11px] text-fixops-muted">{r.rejectReason}</p>}</div> },
  ];

  if (!caps.write) return <Alert tone="error">부품 요청 등록 권한이 없습니다.</Alert>;
  return (
    <>
      <div className={caps.technician ? "grid gap-5 lg:grid-cols-[400px_1fr]" : "grid max-w-2xl gap-5"}>
        <Card className="h-fit p-6">
          <h2 className="mb-5 text-[18px] font-bold">부품 요청</h2>
          <form onSubmit={submit} className="grid gap-4">
            {error && <Alert tone="error">{error}</Alert>}
            <Field label="부품" as="select" searchable value={form.partId} onChange={pickPart} disabled={!caps.partRead}>
              <option value="">부품을 선택하세요</option>
              {/* 직접 입력은 맨 위 (2026-12-10): 부품이 많아도 스크롤 없이 바로 고를 수 있게 */}
              <option value={NEW_PART}>+ 목록에 없는 부품 (직접 입력)</option>
              {list.map((p) => <option key={p.id} value={p.id}>{p.sku} · {p.name} (재고 {p.quantity})</option>)}
            </Field>
            {form.partId === NEW_PART && <Field label="부품명" placeholder="예: 소방 펌프 씰 키트" value={form.newPartName} onChange={set("newPartName")} />}
            {selected && (
              <p className="-mt-2 text-[12px] text-fixops-muted">
                현재 재고 {selected.quantity} / 안전 재고 {selected.safetyStock}
                {selected.quantity < selected.safetyStock && <b className="ml-1 text-fixops-warning">· 부족</b>}
              </p>
            )}
            {/* 부품 정보: 새 부품이면 직접 입력, 등록된 부품이면 SKU·단위는 자동 표시(수정 불가). 분류·안전 재고는 바꾸면 변경 제안 */}
            {(selected || form.partId === NEW_PART) && (
              <div className="grid grid-cols-2 gap-3">
                <Field label="부품 코드 (SKU)" placeholder="예: PRT-0010" readOnly={!!selected}
                  value={selected ? selected.sku : form.sku} onChange={set("sku")} className={selected ? "bg-fixops-background" : ""} />
                <Field label="분류" placeholder="예: 펌프" maxLength={64}
                  value={categoryValue} onChange={set("category")} />
                <Field label="단위" placeholder="EA" readOnly={!!selected}
                  value={selected ? selected.unit || "—" : form.unit} onChange={set("unit")} className={selected ? "bg-fixops-background" : ""} />
                <Field label="안전 재고" type="number" min="0"
                  value={safetyValue} onChange={set("safetyStock")} />
              </div>
            )}
            {selected && (
              <p className="-mt-2 text-[11px] text-fixops-muted">
                {safetyProposed || categoryProposed
                  ? <>
                      {safetyProposed && <>안전 재고 <b className="text-fixops-primary">{selected.safetyStock} → {Number(form.safetyStock)}</b> </>}
                      {categoryProposed && <>분류 <b className="text-fixops-primary">{selected.category || "없음"} → {form.category.trim() || "없음"}</b> </>}
                      변경을 제안합니다. {infoOnly ? "관리자가 승인하면 바로 반영됩니다." : "관리자가 입고할 때 확인하고 저장합니다."}
                    </>
                  : "분류·안전 재고를 바꾸면 관리자에게 변경을 제안합니다 (바로 바뀌지 않음)."}
              </p>
            )}
            {form.partId === NEW_PART && <p className="-mt-2 text-[11px] text-fixops-muted">새 부품 정보는 관리자가 등록할 때 그대로 채워집니다. 관리자가 수정할 수 있습니다.</p>}
            <div className="grid grid-cols-2 gap-3">
              <Field label="수량" type="number" min={selected ? 0 : 1} value={form.quantity} onChange={set("quantity")}
                hint={selected ? "0이면 부품 없이 분류·안전 재고·사진 변경만 요청" : undefined} />
              <Field label="작업지시 번호 (선택)" type="number" min="1" placeholder="예: 1060" value={form.workOrderId} onChange={set("workOrderId")} />
            </div>
            <Field label="사유" as="textarea" placeholder="예: 교체용, 재고 없음" value={form.reason} onChange={set("reason")} />
            <ImagePicker files={images} onChange={setImages} onError={setError} disabled={saving} />
            <Button type="submit" disabled={saving}>{saving ? "요청 중…" : "요청 보내기"}</Button>
          </form>
        </Card>
        {caps.technician && caps.read && <Card className="p-6">
          <h2 className="mb-4 text-[16px] font-bold">내 요청 내역</h2>
          {requests.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
            : (<>
              {/* PC·태블릿: 표 */}
              <div className="hidden md:block">
                <Table columns={columns} rows={requests.data?.items || []} rowKey={(r) => r.requestId} empty="요청 내역이 없습니다." />
              </div>
              {/* 좁은 화면(768px 미만): 아코디언 */}
              <div className="md:hidden">
                <RequestAccordion items={requests.data?.items || []} openIds={openIds} setOpenIds={setOpenIds} />
              </div>
            </>)}
          {!requests.loading && requests.data && <Pagination page={page} size={REQUESTS_PER_PAGE} total={requests.data.total} onChange={setPage} />}
          <p className="mt-3 text-[12px] text-fixops-muted">관리자가 승인하면 입고 후 [부품 사용]에서 사용할 수 있습니다.</p>
        </Card>}
      </div>
    </>
  );
}

/** 다시 사용 요청 표시 (2026-12-02). 일반 부품 요청과 구분한다 */
export function ReactivateTag({ request }) {
  if (request.requestType !== "REACTIVATE") return null;
  return <span className="ml-2 rounded bg-blue-50 px-2 py-0.5 text-[11px] font-normal text-blue-700">다시 사용 요청</span>;
}

/**
 * 내 요청 내역 아코디언 (2026-12-07, 좁은 화면 전용 — 재고 변동 이력·작업별 부품 사용과 같은 방식)
 *   접힌 줄 : [▸] 부품명(다시 사용 요청 표시) · 요청 시각 · 상태 배지
 *   펼친 줄 : 수량 · 사유 · 사진 · 입고 완료 시각 · 반려 사유
 *   여러 줄을 함께 펼칠 수 있다. [모두 펼치기] / [모두 접기]. 쪽을 넘겨도 펼친 줄은 기억 (요청 번호로)
 */
function RequestAccordion({ items, openIds, setOpenIds }) {
  if (items.length === 0) return <p className="px-2 py-10 text-center text-[13px] text-fixops-muted">요청 내역이 없습니다.</p>;
  const toggle = (id) => setOpenIds((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; });
  const allOpen = items.every((r) => openIds.has(r.requestId));
  const setAll = (open) => setOpenIds((s) => {
    const n = new Set(s);
    items.forEach((r) => (open ? n.add(r.requestId) : n.delete(r.requestId)));
    return n;
  });

  return (
    <div>
      <div className="flex items-center justify-between pb-2 text-[12px] text-fixops-muted">
        <span>부품 · 상태 (눌러서 자세히)</span>
        <button type="button" onClick={() => setAll(!allOpen)} className="font-semibold text-fixops-primary hover:underline">
          {allOpen ? "모두 접기" : "모두 펼치기"}
        </button>
      </div>
      <ul className="divide-y divide-fixops-border border-t border-fixops-border">
        {items.map((r) => {
          const open = openIds.has(r.requestId);
          const detailId = `part-request-${r.requestId}`;
          return (
            <li key={r.requestId} className={open ? "bg-fixops-background/60" : ""}>
              <button type="button" onClick={() => toggle(r.requestId)} aria-expanded={open} aria-controls={detailId}
                className="flex w-full items-center gap-2 px-2 py-3 text-left">
                <span className={`inline-block w-3 shrink-0 text-fixops-muted transition-transform ${open ? "rotate-90" : ""}`} aria-hidden="true">▸</span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-[13px] font-semibold">{r.partName}<ReactivateTag request={r} /></span>
                  <span className="block text-[12px] text-fixops-muted">{formatTime(r.requestedAt)}</span>
                </span>
                <RequestBadge status={r.displayStatus} />
              </button>
              {open && (
                <div id={detailId} className="px-2 pb-4 pl-7">
                  <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-[13px]">
                    <dt className="text-fixops-muted">수량</dt>
                    <dd>{r.requestType === "REACTIVATE" ? "—" : r.quantity === 0 ? "정보 변경" : r.quantity}</dd>
                    <dt className="text-fixops-muted">사유</dt>
                    <dd className="min-w-0 whitespace-pre-wrap break-words">{r.reason || "—"}</dd>
                    {r.receivedAt && (<><dt className="text-fixops-muted">입고 완료</dt><dd className="font-semibold text-fixops-success">
                      {receivedQuantityText(r) && <span className={r.receivedQuantity !== r.quantity ? "text-amber-700" : ""}>{receivedQuantityText(r)} · </span>}
                      {formatTime(r.receivedAt)}</dd></>)}
                    {r.rejectReason && (<><dt className="text-fixops-muted">{r.approvalCanceled ? "취소 사유" : "반려 사유"}</dt><dd className="min-w-0 break-words">{r.rejectReason}</dd></>)}
                  </dl>
                  <RequestImageThumbs request={r} />
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}
