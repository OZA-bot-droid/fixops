import { usageCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useEffect, useState } from "react";
import { Alert, Button, Field, ModalCloseButton } from "../../../components/ui";
import useModalPresence from "../../../components/ui/useModalPresence";
import useDialogLifecycle from "../../../components/ui/useDialogLifecycle";
import { useOrganization } from "../../member/OrganizationProvider";
import { inventoryErrorMessage, listUsableWorkOrders, newOperationKey, recordUsageBatch } from "../inventoryApi";
import { PartImage } from "../inventoryImages";
import useLoad from "./useLoad";
import { formatVisitStart } from "../inventoryUi";
import { labels as WORK_ORDER_STATUS } from "../../workorder/utils/constants";   // 작업 관리 화면과 같은 이름 (작업 중, 배정 완료)

/**
 * 부품 사용 등록 창 (Figma 36 "부품 사용 등록"). ADMIN·TECHNICIAN 공통.
 *
 * 여러 부품 한 번에 (2026-12-07, B안 + 서버 묶음 API)
 *   작업지시는 한 번만 고르고, [+ 부품 추가] 로 줄을 늘려 부품·수량을 여러 개 고른다 (최대 20줄).
 *
 * 작업지시 고르기 (2026-12-07) — 번호를 직접 적는 대신, 등록된 작업지시 중 부품을 쓸 수 있는 것을 불러온다.
 *   ✅ WorkOrder 목록 조회: 기술자는 GET /work-orders/my (나에게 배정된 것), 관리자는 GET /work-orders (조직 전체)
 *   배정됨(ASSIGNED)·진행 중(IN_PROGRESS) 만 보여 준다 (부품 사용 허용 상태와 같음). 진행 중을 먼저.
 *   목록을 못 불러오면 예전처럼 번호를 직접 적을 수 있다 (서버가 어차피 다시 확인한다).
 *   [사용 등록] 을 누르면 POST /inventory/usages/batch 로 한 번에 보낸다.
 *   서버는 한 트랜잭션으로 처리한다 → 한 부품이라도 재고가 모자라면 아무것도 차감하지 않는다.
 *   그때 서버가 알려 준 부품(details.partId)의 줄을 빨간 테두리로 표시한다.
 *
 * 멱등 키
 *   보낼 내용(작업지시·부품·수량)이 바뀔 때마다 새 키를 만든다.
 *   실패 후 내용을 안 바꾸고 다시 누르면 같은 키로 재시도한다 (응답만 못 받은 경우 중복 차감 방지).
 *   내용을 바꾸고 누르면 새 키 → 서버가 "같은 키로 다른 내용"(409)이라고 거부하지 않는다.
 *
 * 화면 크기별 모양 (2026-12-02, 모바일 대응)
 *   휴대폰(sm 미만): 화면 아래에서 올라오는 시트. 높이는 화면의 90% 까지, 내용은 안에서 스크롤,
 *                   [취소]·[사용 등록] 은 맨 아래에 고정하고 반반 크게 (엄지로 누르기 쉽게)
 *   PC·태블릿     : 가운데 창
 *   공용 Modal(components/ui)은 다른 화면도 쓰므로 바꾸지 않고, 이 창만 따로 그린다.
 *   열기·닫기 동작과 닫기 버튼은 공용 Modal 과 같은 것을 쓴다 (2026-12-14, 팀 공용 modal UI 반영):
 *     useModalPresence(열고 닫힐 때 애니메이션) · useDialogLifecycle(Esc·포커스·뒤 화면 스크롤 막기) · ModalCloseButton
 *
 * 장바구니와 함께 쓰기 (2026-12-07, C안 + 창 안 줄 추가)
 *   items        : 처음 줄들 [{ partId, quantity }]. 부품 사용 화면의 장바구니(카드 [담기])에서 넘어온다.
 *   onItemsChange: 창에서 줄을 고치면 고른 줄들을 부모에게 알려 준다 → 창을 닫아도 장바구니에 그대로 남는다.
 *   items 가 없으면(작업별 부품 사용 화면) 빈 줄 하나로 시작한다.
 *   defaultPartId: 줄 하나를 그 부품으로 채워서 연다 (items 가 없을 때만).
 */
const MAX_ROWS = 20;
let rowSeq = 0;
const newRow = (partId = "") => {
  const empty = partId === "" || partId == null;
  return { rowId: ++rowSeq, partId: empty ? "" : String(partId), quantity: 1, choosing: empty };
};

export default function UsePartModal({ open, onClose, parts, onDone, defaultPartId, items, onItemsChange }) {
  const [workOrderId, setWorkOrderId] = useState("");
  const scope=useOrganization();
  const {activeRole}=scope;
  const caps=usageCapabilities(scope);
  const workOrders = useLoad((signal) => open && caps.write && caps.workOrders ? listUsableWorkOrders({ mine: activeRole === "TECHNICIAN" }, signal) : Promise.resolve([]), [open,activeRole,caps.write,caps.workOrders]);
  const [rows, setRows] = useState(() => (items?.length
    ? items.map((it) => ({ ...newRow(it.partId), quantity: it.quantity ?? 1 }))
    : [newRow(defaultPartId ?? "")]));
  const [key, setKey] = useState(() => newOperationKey("usage-batch"));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [errorPartId, setErrorPartId] = useState(null);   // 서버·화면이 알려 준 문제 부품 (빨간 테두리)

  const findPart = (id) => parts.find((p) => String(p.id) === String(id));
  const chosenIds = rows.map((r) => r.partId).filter(Boolean);
  const canAddRow = rows.length < MAX_ROWS && parts.some((p) => p.quantity > 0 && !chosenIds.includes(String(p.id)));

  // 보낼 내용이 바뀌면 새 멱등 키 (같은 내용으로 다시 누르면 같은 키 = 안전한 재시도)
  const signature = JSON.stringify([workOrderId, rows.map((r) => [r.partId, r.quantity])]);
  useEffect(() => { setKey(newOperationKey("usage-batch")); }, [signature]);

  // 줄이 바뀌면 장바구니도 같이 바꾼다 (고른 줄만, 수량은 숫자로)
  const rowsSignature = JSON.stringify(rows.map((r) => [r.partId, r.quantity]));
  useEffect(() => {
    onItemsChange?.(rows.filter((r) => r.partId).map((r) => ({ partId: Number(r.partId), quantity: Number(r.quantity) || 1 })));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rowsSignature]);

  const updateRow = (rowId, patch) => {
    setRows((rs) => rs.map((r) => (r.rowId === rowId ? { ...r, ...patch } : r)));
    setErrorPartId(null);
  };
  // 마지막 한 줄을 지우면 빈 줄 하나를 남긴다
  const removeRow = (rowId) => setRows((rs) => (rs.length === 1 ? [newRow()] : rs.filter((r) => r.rowId !== rowId)));
  const addRow = () => setRows((rs) => [...rs, newRow()]);
  const step = (row, d) => {
    const max = findPart(row.partId)?.quantity ?? 0;
    updateRow(row.rowId, { quantity: Math.min(Math.max(1, (Number(row.quantity) || 0) + d), Math.max(1, max)) });
  };

  // 공용 Modal 과 같은 열기·닫기 동작 (2026-12-14)
  //   useModalPresence  : 닫을 때 사라지는 애니메이션이 끝날 때까지 창을 잠깐 남겨 둔다
  //   useDialogLifecycle: 뒤 화면 스크롤 막기, Esc 로 닫기(펼친 선택칸이 있으면 그것부터 닫힘),
  //                       Tab 이 창 밖으로 나가지 않게, 닫으면 창을 연 버튼으로 포커스를 돌려줌
  const shown = open && caps.write;
  const { present, state, finish } = useModalPresence(shown);
  const dialogRef = useDialogLifecycle(shown, onClose);

  // form 의 noValidate: 브라우저 기본 검사(영어 말풍선) 대신 아래에서 한국어로 알려 준다
  async function submit(e) {
    e?.preventDefault();
    setError("");
    setErrorPartId(null);
    if (!caps.write) return setError("부품 사용 권한이 없습니다.");
    const wo = Number(workOrderId);
    if (!Number.isSafeInteger(wo) || wo<=0) return setError("작업지시를 골라 주세요.");
    const filled = rows.filter((r) => r.partId);
    if (filled.length === 0) return setError("사용할 부품을 1개 이상 골라 주세요.");
    for (const r of filled) {
      const p = findPart(r.partId);
      const qty = Number(r.quantity);
      if (!Number.isInteger(qty) || qty < 1) { setErrorPartId(r.partId); return setError(`${p?.name ?? "부품"}의 수량을 확인해 주세요.`); }
      if (p && qty > p.quantity) { setErrorPartId(r.partId); return setError(`${p.name}: 재고(${p.quantity})보다 많이 사용할 수 없습니다.`); }
    }
    const payload = filled.map((r) => ({ partId: Number(r.partId), quantity: Number(r.quantity) }));
    setSaving(true);
    try {
      const result = await recordUsageBatch({ workOrderId: wo, items: payload }, key);
      onDone?.(result);
      onClose();
    } catch (err) {
      // 같은 key 유지 → 내용을 안 바꾸고 다시 누르면 재시도
      const badId = err?.response?.data?.error?.details?.partId;
      const bad = badId != null ? findPart(badId) : null;
      if (badId != null) setErrorPartId(String(badId));
      setError(`${bad ? `${bad.name}: ` : ""}${inventoryErrorMessage(err)}${filled.length > 1 ? " (아무 부품도 차감되지 않았습니다)" : ""}`);
    } finally {
      setSaving(false);
    }
  }

  if (!present || !caps.write) return null;
  return (
    <div role="presentation" data-modal-motion={state} onAnimationEnd={finish}
      onMouseDown={(e) => { if (open && e.target === e.currentTarget) onClose?.(); }}
      className="fixops-motion-overlay fixed inset-0 z-50 flex items-end justify-center bg-slate-900/55 sm:items-center sm:p-4">
      <form ref={dialogRef} tabIndex={-1} inert={!open} aria-hidden={!open ? true : undefined}
        onSubmit={submit} noValidate role="dialog" aria-modal="true" aria-label="부품 사용 등록"
        className="fixops-motion-dialog flex max-h-[90dvh] w-full flex-col rounded-t-2xl bg-white shadow-2xl sm:max-w-[560px] sm:rounded-2xl">
        {/* 머리: 휴대폰에서는 위쪽 손잡이 모양 */}
        <header className="shrink-0 px-5 pt-3 sm:px-7 sm:pt-7">
          <div className="mx-auto mb-3 h-1.5 w-10 rounded-full bg-slate-200 sm:hidden" aria-hidden="true" />
          <div className="fixops-modal-header">
            <div className="fixops-modal-heading">
              <h2 className="text-lg font-bold sm:text-xl">부품 사용 등록</h2>
              <p className="mt-1 text-[12px] text-fixops-muted sm:text-sm">배정되었거나 진행 중인 작업에만 사용할 수 있습니다. 여러 부품은 전부 함께 차감되며, 하나라도 안 되면 아무것도 차감되지 않습니다.</p>
            </div>
            <ModalCloseButton onClose={onClose} disabled={!open} />
          </div>
        </header>

        {/* 내용: 길어지면 이 부분만 스크롤 */}
        <div className="mt-3 grid min-h-0 gap-4 overflow-y-auto border-t border-fixops-border px-5 py-4 sm:mt-5 sm:px-7 sm:py-5">
          {error && <Alert tone="error">{error}</Alert>}
          {!caps.workOrders || workOrders.error ? (
            // 목록을 못 불러오면 번호를 직접 적는다
            <Field label="작업지시 번호" type="number" inputMode="numeric" min="1" placeholder="예: 1045" value={workOrderId}
              hint={caps.workOrders ? "작업지시 목록을 불러오지 못해 번호를 직접 입력합니다." : "작업지시 조회 권한 없이 번호로 등록합니다. 서버에서 작업 범위와 상태를 확인합니다."} onChange={(e) => setWorkOrderId(e.target.value)} />
          ) : (
            <Field label="작업지시" as="select" searchable value={workOrderId} disabled={workOrders.loading}
              hint={!workOrders.loading && !(workOrders.data || []).length
                ? (activeRole === "TECHNICIAN" ? "나에게 배정되었거나 진행 중인 작업지시가 없습니다." : "배정되었거나 진행 중인 작업지시가 없습니다.")
                : undefined}
              onChange={(e) => setWorkOrderId(e.target.value)}>
              <option value="">{workOrders.loading ? "작업지시 불러오는 중…" : "작업지시를 선택하세요"}</option>
              {(workOrders.data || []).map((w) => (
                <option key={w.id} value={w.id}>
                  {/* 방문 시간 · WO-번호 · 작업지시명 (상태) 순 (2026-12-09). 방문 예약이 없으면 "방문 미정" */}
                  {w.visitStartAt ? formatVisitStart(w.visitStartAt) : "방문 미정"} · WO-{w.id} · {w.title} ({WORK_ORDER_STATUS[w.status] || w.status})
                </option>
              ))}
            </Field>
          )}

          <div className="grid gap-2">
            <div className="flex items-center justify-between">
              <p className="text-[13px] font-semibold">사용할 부품 <span className="font-normal text-fixops-muted">({chosenIds.length}종)</span></p>
            </div>

            {rows.map((row, index) => (
              <UsageRow key={row.rowId} row={row} index={index} parts={parts} part={findPart(row.partId)}
                takenIds={chosenIds.filter((id) => id !== row.partId)} invalid={errorPartId != null && errorPartId === row.partId}
                onPick={(partId) => updateRow(row.rowId, { partId, quantity: 1, choosing: !partId })}
                onChange={(patch) => updateRow(row.rowId, patch)} onStep={(d) => step(row, d)}
                onRemove={() => removeRow(row.rowId)} canRemove={rows.length > 1 || !!row.partId} />
            ))}

            <button type="button" onClick={addRow} disabled={!canAddRow}
              className="h-[46px] rounded-[9px] border border-dashed border-fixops-primary text-[14px] font-semibold text-fixops-primary disabled:border-fixops-border disabled:text-fixops-muted">
              + 부품 추가
            </button>
          </div>
        </div>

        {/* 버튼: 휴대폰은 반반 크게, PC 는 오른쪽 정렬. 아이폰 아래 홈 막대에 가리지 않게 여백 */}
        <footer className="grid shrink-0 grid-cols-2 gap-2 border-t border-fixops-border px-5 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] sm:flex sm:justify-end sm:px-7 sm:pb-6 sm:pt-5">
          <Button type="button" variant="secondary" onClick={onClose}>취소</Button>
          <Button type="submit" disabled={saving}>{saving ? "처리 중…" : chosenIds.length > 1 ? `${chosenIds.length}종 사용 등록` : "사용 등록"}</Button>
        </footer>
      </form>
    </div>
  );
}

/**
 * 부품 한 줄 (2026-12-07 작게 정리)
 *   고른 뒤 : [사진] [SKU·이름·재고] [− 수량 +] [✕]  — 한 줄에 다 들어간다
 *             SKU·이름을 누르면 부품을 바꾸는 선택 칸으로 바뀐다 (따로 있던 [변경] 버튼 대신)
 *   고르기 전: [부품 선택 칸] [✕]  (바꾸는 중이면 ✕ 자리에 [취소])
 * 다른 줄에서 이미 고른 부품은 선택 칸에서 고를 수 없다 (서버도 같은 부품 두 줄이면 400).
 */
function UsageRow({ row, index, parts, part, takenIds, invalid, onPick, onChange, onStep, onRemove, canRemove }) {
  const max = part?.quantity ?? 0;
  const qty = Number(row.quantity);
  // min-w-0: 줄이 화면 폭보다 넓어지지 않게 (부모가 grid 라서 기본값이면 글자 길이만큼 버틴다 → 좁은 폰에서 ✕ 가 화면 밖으로)
  const box = `min-w-0 rounded-xl border p-2 ${invalid ? "border-fixops-danger bg-red-50" : "border-fixops-border bg-fixops-background"}`;
  const removeButton = canRemove && (
    <button type="button" onClick={onRemove} aria-label={`부품 ${index + 1} 줄 삭제`}
      className="grid h-8 w-8 shrink-0 place-items-center rounded-full text-base text-fixops-muted hover:bg-white">✕</button>
  );

  if (!part || row.choosing) {
    return (
      <div className={`${box} flex items-center gap-2`}>
        <div className="min-w-0 flex-1">
          <Field label={`부품 ${index + 1}`} as="select" searchable value={row.partId} onChange={(e) => onPick(e.target.value)}>
            <option value="">부품을 선택하세요</option>
            {parts.map((p) => {
              const taken = takenIds.includes(String(p.id));
              return (
                <option key={p.id} value={p.id} disabled={p.quantity === 0 || taken}>
                  {p.sku} · {p.name} (재고 {p.quantity}){taken ? " · 이미 추가됨" : ""}
                </option>
              );
            })}
          </Field>
        </div>
        {part
          ? <Button type="button" size="sm" variant="secondary" className="mt-6 shrink-0" onClick={() => onChange({ choosing: false })}>취소</Button>
          : <div className="mt-6">{removeButton}</div>}
      </div>
    );
  }

  return (
    <div className={`${box} flex items-center gap-2`}>
      {/* 사진이 없으면 같은 크기의 빈 칸 (줄마다 이름 위치가 같게) */}
      {/* 아주 좁은 폰(360px 미만)에서는 사진 칸을 숨겨 이름 자리를 남긴다 */}
      <div className="h-10 w-10 shrink-0 overflow-hidden max-[359px]:hidden rounded-lg border border-fixops-border bg-white">
        <PartImage part={part} className="h-10 w-10 !border-0 !rounded-none" />
      </div>
      {/* SKU·이름을 누르면 부품 바꾸기 */}
      <button type="button" onClick={() => onChange({ choosing: true })} title="눌러서 다른 부품으로 변경"
        className="min-w-0 flex-1 rounded-md px-1 py-0.5 text-left hover:bg-white">
        <p className="truncate text-[11px] text-fixops-muted">{part.sku} · 재고 {part.quantity}</p>
        <p className="truncate text-[13px] font-semibold underline decoration-dotted decoration-fixops-muted underline-offset-2">{part.name}</p>
      </button>
      {/* 수량: [-] 입력 [+] */}
      <div className="flex shrink-0 items-center gap-1" role="group" aria-label={`${part.name} 사용 수량`}>
        <button type="button" onClick={() => onStep(-1)} disabled={qty <= 1} aria-label="1개 줄이기"
          className="grid h-9 w-9 place-items-center rounded-lg border border-fixops-border bg-white text-lg disabled:opacity-40">−</button>
        <input type="number" inputMode="numeric" min="1" max={max || undefined} value={row.quantity} aria-label="사용 수량"
          onChange={(e) => onChange({ quantity: e.target.value })}
          className="h-9 w-12 rounded-lg border border-fixops-border bg-white text-center [appearance:textfield] [&::-webkit-inner-spin-button]:appearance-none [&::-webkit-outer-spin-button]:appearance-none text-[14px] font-semibold outline-none focus:border-fixops-primary focus:ring-2 focus:ring-blue-100" />
        <button type="button" onClick={() => onStep(1)} disabled={qty >= max} aria-label="1개 늘리기"
          className="grid h-9 w-9 place-items-center rounded-lg border border-fixops-border bg-white text-lg disabled:opacity-40">+</button>
      </div>
      {removeButton}
    </div>
  );
}
