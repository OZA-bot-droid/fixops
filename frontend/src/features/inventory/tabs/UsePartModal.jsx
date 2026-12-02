import { useEffect, useState } from "react";
import { Alert, Button, Field } from "../../../components/ui";
import { inventoryErrorMessage, newOperationKey, recordUsage } from "../inventoryApi";
import { PartImage } from "../inventoryImages";

/**
 * 부품 사용 등록 창 (Figma 36 "부품 사용 등록"). ADMIN·TECHNICIAN 공통.
 * 멱등 키는 창을 열 때 한 번 만들고, 실패 후 다시 누르면 같은 키로 재시도한다 (중복 차감 방지).
 * 성공하면 다음 사용을 위해 새 키를 만든다.
 *
 * 화면 크기별 모양 (2026-12-02, 모바일 대응)
 *   휴대폰(sm 미만): 화면 아래에서 올라오는 시트. 높이는 화면의 90% 까지, 내용은 안에서 스크롤,
 *                   [취소]·[사용 등록] 은 맨 아래에 고정하고 반반 크게 (엄지로 누르기 쉽게)
 *   PC·태블릿     : 지금처럼 가운데 창
 *   공용 Modal(components/ui)은 다른 화면도 쓰므로 바꾸지 않고, 이 창만 따로 그린다.
 *
 * 카드의 [사용] 으로 열면(defaultPartId) 부품을 고르는 칸 대신 그 부품의 사진·이름·재고를 보여 준다.
 * 다른 부품으로 바꾸려면 [변경] 을 누른다.
 */
export default function UsePartModal({ open, onClose, parts, onDone, defaultPartId }) {
  const [form, setForm] = useState({ workOrderId: "", partId: defaultPartId ?? "", quantity: 1 });
  const [choosing, setChoosing] = useState(defaultPartId == null);   // 부품 고르는 칸을 보여 줄지
  const [key, setKey] = useState(() => newOperationKey("usage"));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));
  const part = parts.find((p) => String(p.id) === String(form.partId));
  const max = part?.quantity ?? 0;
  const qty = Number(form.quantity);
  const step = (d) => setForm((f) => ({ ...f, quantity: Math.min(Math.max(1, (Number(f.quantity) || 0) + d), Math.max(1, max)) }));

  // 열려 있는 동안 뒤 화면이 같이 스크롤되지 않게 막고, Esc 로 닫는다
  useEffect(() => {
    if (!open) return;
    const before = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKey = (e) => { if (e.key === "Escape") onClose?.(); };
    window.addEventListener("keydown", onKey);
    return () => { document.body.style.overflow = before; window.removeEventListener("keydown", onKey); };
  }, [open, onClose]);

  // form 의 noValidate: 브라우저 기본 검사(영어 말풍선) 대신 아래에서 한국어로 알려 준다
  async function submit(e) {
    e?.preventDefault();
    setError("");
    const body = { workOrderId: Number(form.workOrderId), partId: Number(form.partId), quantity: qty };
    if (!body.workOrderId || !body.partId || !Number.isInteger(qty) || qty < 1) return setError("작업지시 번호, 부품, 수량을 확인해 주세요.");
    if (part && qty > part.quantity) return setError(`재고(${part.quantity})보다 많이 사용할 수 없습니다.`);
    setSaving(true);
    try {
      const result = await recordUsage(body, key);
      setKey(newOperationKey("usage"));
      onDone?.(result);
      onClose();
    } catch (err) {
      setError(inventoryErrorMessage(err)); // 같은 key 유지 → 다시 누르면 재시도
    } finally {
      setSaving(false);
    }
  }

  if (!open) return null;
  return (
    <div role="presentation" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose?.(); }}
      className="fixed inset-0 z-50 flex items-end justify-center bg-slate-900/55 sm:items-center sm:p-4">
      <form onSubmit={submit} noValidate role="dialog" aria-modal="true" aria-label="부품 사용 등록"
        className="flex max-h-[90dvh] w-full flex-col rounded-t-2xl bg-white shadow-2xl sm:max-w-[520px] sm:rounded-2xl">
        {/* 머리: 휴대폰에서는 위쪽 손잡이 모양 */}
        <header className="shrink-0 px-5 pt-3 sm:px-7 sm:pt-7">
          <div className="mx-auto mb-3 h-1.5 w-10 rounded-full bg-slate-200 sm:hidden" aria-hidden="true" />
          <div className="flex items-start justify-between gap-3">
            <div>
              <h2 className="text-lg font-bold sm:text-xl">부품 사용 등록</h2>
              <p className="mt-1 text-[12px] text-fixops-muted sm:text-sm">진행 중인 작업에만 사용할 수 있습니다. 사용하면 재고가 바로 차감됩니다.</p>
            </div>
            <button type="button" onClick={onClose} aria-label="닫기" className="-mr-1 grid h-9 w-9 shrink-0 place-items-center text-2xl text-fixops-muted">×</button>
          </div>
        </header>

        {/* 내용: 길어지면 이 부분만 스크롤 */}
        <div className="mt-3 grid min-h-0 gap-4 overflow-y-auto border-t border-fixops-border px-5 py-4 sm:mt-5 sm:px-7 sm:py-5">
          {error && <Alert tone="error">{error}</Alert>}
          <Field label="작업지시 번호" type="number" inputMode="numeric" min="1" placeholder="예: 1045" value={form.workOrderId} onChange={set("workOrderId")} />

          {part && !choosing ? (
            <div className="grid gap-2">
              <p className="text-[13px] font-semibold">부품</p>
              <div className="flex items-center gap-3 rounded-xl border border-fixops-border bg-fixops-background p-3">
                <PartImage part={part} className="h-12 w-12" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[12px] text-fixops-muted">{part.sku}</p>
                  <p className="truncate text-[14px] font-semibold">{part.name}</p>
                  <p className="text-[12px] text-fixops-muted">재고 <b className="text-fixops-text">{part.quantity}</b> {part.unit || "EA"}</p>
                </div>
                <Button type="button" size="sm" variant="secondary" onClick={() => setChoosing(true)}>변경</Button>
              </div>
            </div>
          ) : (
            <Field label="부품" as="select" searchable value={form.partId} onChange={(e) => setForm((f) => ({ ...f, partId: e.target.value, quantity: 1 }))}>
              <option value="">부품을 선택하세요</option>
              {parts.map((p) => <option key={p.id} value={p.id} disabled={p.quantity === 0}>{p.sku} · {p.name} (재고 {p.quantity})</option>)}
            </Field>
          )}

          {/* 수량: 휴대폰에서 숫자 입력이 불편해서 [-] [+] 버튼을 함께 둔다 */}
          <div className="grid gap-2">
            <label htmlFor="use-qty" className="text-[13px] font-semibold">사용 수량</label>
            <div className="flex items-center gap-2">
              <button type="button" onClick={() => step(-1)} disabled={qty <= 1} aria-label="1개 줄이기"
                className="grid h-[46px] w-[46px] shrink-0 place-items-center rounded-[9px] border border-fixops-border text-xl disabled:opacity-40">−</button>
              <input id="use-qty" type="number" inputMode="numeric" min="1" max={max || undefined} value={form.quantity} onChange={set("quantity")}
                className="h-[46px] w-full min-w-0 rounded-[9px] border border-fixops-border bg-white px-4 text-center [appearance:textfield] [&::-webkit-inner-spin-button]:appearance-none [&::-webkit-outer-spin-button]:appearance-none text-[15px] font-semibold outline-none focus:border-fixops-primary focus:ring-2 focus:ring-blue-100" />
              <button type="button" onClick={() => step(1)} disabled={!part || qty >= max} aria-label="1개 늘리기"
                className="grid h-[46px] w-[46px] shrink-0 place-items-center rounded-[9px] border border-fixops-border text-xl disabled:opacity-40">+</button>
            </div>
            {part && <p className="text-xs text-fixops-muted">최대 {part.quantity} {part.unit || "EA"}</p>}
          </div>
        </div>

        {/* 버튼: 휴대폰은 반반 크게, PC 는 오른쪽 정렬. 아이폰 아래 홈 막대에 가리지 않게 여백 */}
        <footer className="grid shrink-0 grid-cols-2 gap-2 border-t border-fixops-border px-5 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] sm:flex sm:justify-end sm:px-7 sm:pb-6 sm:pt-5">
          <Button type="button" variant="secondary" onClick={onClose}>취소</Button>
          <Button type="submit" disabled={saving}>{saving ? "처리 중…" : "사용 등록"}</Button>
        </footer>
      </form>
    </div>
  );
}
