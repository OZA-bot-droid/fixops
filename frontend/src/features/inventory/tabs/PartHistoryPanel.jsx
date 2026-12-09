import { useOrganization } from "../../member/OrganizationProvider";
import { partCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Field, Modal } from "../../../components/ui";
import { adjustStock, inventoryErrorMessage, listMovements, newOperationKey, receiveStock, requestReactivation, setPartActive } from "../inventoryApi";
import { Delta, MovementBadge, Pills, StockBadge, Table, formatTime } from "../inventoryUi";
import { PartImage } from "../inventoryImages";
import useLoad from "./useLoad";
import MovementCsvButton from "./MovementCsvButton";

/**
 * 부품 하나의 재고 변동 이력 (부품·재고 목록에서 SKU 또는 부품명을 누르면 열림)
 *   모달 창이 아니라, 목록 표가 있던 카드 자리를 이 화면으로 바꿔 보여 준다.
 *   오른쪽 위 [← 목록으로] 버튼으로 다시 목록으로 돌아간다.
 *   이력 조회 : ✅ GET /inventory/movements?partId= (D12)
 *   부품 입고 : ✅ POST /inventory/receipts — 오른쪽 위 "부품 입고" 버튼으로 이 창 안에서 바로 입고
 *   재고 조정 : ✅ POST /inventory/adjustments (D14) — 실사로 장부와 실제가 다를 때 ± 와 사유(필수). 비활성 부품도 가능
 *   사용 중지 : ✅ POST /inventory/parts/{id}/deactivate | activate (2026-12-01) — 제목 옆 [사용 중지] / [다시 사용]
 *               재고가 남아 있어도 중지할 수 있고, 확인 창에 남은 수량을 보여 준다.
 *               중지되면 입고·사용·요청이 막히고 반납·조정은 된다 (팀장 결정)
 *
 * readOnly : true 면 보기만 (기술자, 2026-12-01). [재고 조정]·[+ 부품 입고]·[다시 사용] 을 숨긴다
 * canDeactivate : readOnly 여도 [사용 중지] 는 보인다 (기술자도 중지만 가능, 되돌리기는 관리자)
 *                 중지된 부품이면 그 자리에 [다시 사용 요청] (관리자가 승인하면 다시 사용, 2026-12-02)
 * onBack   : [← 목록으로] 를 누르면 부르는 함수
 * onChanged: 입고가 끝나면 부르는 함수 (목록의 수량을 새로 고치기 위해)
 */
export default function PartHistoryPanel({ part, onBack, onChanged, readOnly = false, canDeactivate = false }) {
  const scope = useOrganization();
  const caps = partCapabilities(scope);
  const technician = scope.activeRole === "TECHNICIAN";
  const canReadHistory = technician || caps.history;
  const canChangeStatus = !readOnly && caps.write;
  const canWriteStock = !readOnly && caps.stock;
  const canShowImage = technician || caps.read;
  const [type, setType] = useState("ALL");
  const [quantity, setQuantity] = useState(part.quantity);   // 입고 후 바뀐 수량을 창 안에서 바로 보여 주기 위해
  const [form, setFormMode] = useState(null);                 // 열린 입력칸: null | "receive" | "adjust"
  const receiving = form === "receive";
  const [notice, setNotice] = useState("");
  const { loading, error, data, reload } = useLoad(() => canReadHistory ? listMovements({ partId: part.id, type }) : Promise.resolve([]), [part.id, type, canReadHistory]);
  const rows = data || [];
  const totalIn = rows.filter((m) => m.delta > 0).reduce((s, m) => s + m.delta, 0);
  const totalOut = rows.filter((m) => m.delta < 0).reduce((s, m) => s - m.delta, 0);
  const [status, setStatus] = useState(part.status);         // 사용 중지·다시 사용 후 바뀐 상태를 바로 보여 주기 위해
  const [confirming, setConfirming] = useState(false);        // 사용 중지·다시 사용 확인 창
  const [askingReactivate, setAskingReactivate] = useState(false);
  const [csvError, setCsvError] = useState("");   // CSV 내려받기 실패·잘림 문구   // 다시 사용 요청 창 (기술자)
  const inactive = status === "INACTIVE";
  const current = { ...part, quantity, status };

  function handleStatusChanged(updated) {
    setStatus(updated.status);
    setQuantity(updated.quantity);
    setConfirming(false);
    setFormMode(null);
    setNotice(updated.status === "INACTIVE" ? "사용 중지했습니다. 입고·사용·요청이 막힙니다." : "다시 사용합니다.");
    onChanged?.();   // 목록(사용 중 / 비활성 필터)도 새로 고침
  }

  function handleAdjusted(result, delta) {
    setQuantity(result.remainingQuantity);
    setFormMode(null);
    setNotice(`${delta > 0 ? "+" : ""}${delta}개 조정했습니다. 현재 재고 ${result.remainingQuantity}`);
    reload();
    onChanged?.();
  }

  function handleReceived(result, qty) {
    setQuantity(result.remainingQuantity);
    setFormMode(null);
    setNotice(`${qty}개를 입고했습니다. 현재 재고 ${result.remainingQuantity}`);
    reload();          // 이 창의 이력 새로 고침
    onChanged?.();     // 뒤의 목록 수량 새로 고침
  }

  const columns = [
    { key: "occurredAt", label: "일시", render: (m) => formatTime(m.occurredAt) },
    { key: "type", label: "구분", render: (m) => <MovementBadge type={m.type} /> },
    { key: "delta", label: "변동", render: (m) => <Delta value={m.delta} /> },
    { key: "remaining", label: "변동 후" },
    { key: "actor", label: "처리자" },
    { key: "note", label: "메모", render: (m) => m.note || "—" },
  ];

  return (
    <div className="p-4">
      {/* 제목 + 오른쪽 위 뒤로가기 */}
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3 border-b border-fixops-border pb-4">
        <div className="flex items-start gap-3">
          {canShowImage && <PartImage part={part} />}
          <div>
            <h2 className="text-[18px] font-bold">{part.sku} · {part.name}</h2>
            <p className="mt-1 text-[12px] text-fixops-muted">이 부품의 입고·사용·반납·조정 기록입니다.</p>
          </div>
        </div>
        <div className="flex gap-2">
          {/* 관리자: 중지·다시 사용 둘 다 / 기술자: 중지만 (다시 사용은 관리자) */}
          {(canChangeStatus || (technician && canDeactivate && !inactive)) && (
            <Button variant={inactive ? "primary" : "danger"} size="sm" onClick={() => { setConfirming(true); setNotice(""); }}>
              {inactive ? "다시 사용" : "사용 중지"}
            </Button>
          )}
          {/* 기술자: 중지된 부품은 [사용 중지] 자리에 [다시 사용 요청] (관리자가 승인해야 바뀜) */}
          {technician && readOnly && canDeactivate && inactive && (
            <Button variant="primary" size="sm" onClick={() => { setAskingReactivate(true); setNotice(""); }}>다시 사용 요청</Button>
          )}
          <Button variant="secondary" size="sm" onClick={onBack}>← 목록으로</Button>
        </div>
      </div>
      {inactive && (
        <div className="mb-4"><Alert tone="error">사용 중지된 부품입니다. 입고·사용·요청은 막히고, 반납·재고 조정만 할 수 있습니다.{readOnly && " 다시 사용하려면 [다시 사용 요청]을 보내세요. 관리자가 승인하면 다시 사용할 수 있습니다."}</Alert></div>
      )}
      {technician && canDeactivate && askingReactivate && (
        <ReactivateRequest partId={part.id} name={`${part.sku} · ${part.name}`} onClose={() => setAskingReactivate(false)}
          onDone={() => { setAskingReactivate(false); setNotice("다시 사용 요청을 보냈습니다. 관리자가 승인하면 다시 사용할 수 있습니다. ([부품 요청] 탭의 내 요청 내역에서 확인)"); }} />
      )}
      {(canChangeStatus || (technician && canDeactivate && !inactive)) && confirming && (
        <StatusConfirm partId={part.id} name={`${part.sku} · ${part.name}`} quantity={quantity} unit={part.unit}
          active={inactive} onClose={() => setConfirming(false)} onDone={handleStatusChanged} />
      )}

      {/* 요약 + 부품 입고 버튼 */}
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-[13px]">
          <span>현재 <b>{quantity}</b> / 안전 {part.safetyStock} {part.unit || ""}</span>
          <StockBadge part={current} />
          {canReadHistory && <span className="text-fixops-muted">늘어난 합계 <b className="text-fixops-primary">+{totalIn}</b> · 줄어든 합계 <b className="text-fixops-danger">-{totalOut}</b></span>}
        </div>
        {canWriteStock && <div className="flex gap-2">
          <Button size="sm" variant="secondary"
            onClick={() => { setFormMode((m) => (m === "adjust" ? null : "adjust")); setNotice(""); }}>
            {form === "adjust" ? "조정 닫기" : "- 재고 조정"}
          </Button>
          <Button size="sm" variant={receiving ? "secondary" : "primary"} disabled={inactive}
            title={inactive ? "사용 중지된 부품에는 입고할 수 없습니다" : undefined}
            onClick={() => { setFormMode((m) => (m === "receive" ? null : "receive")); setNotice(""); }}>
            {receiving ? "입고 닫기" : "+ 부품 입고"}
          </Button>
        </div>}
      </div>

      {notice && <div className="mb-3"><Alert tone="success">{notice}</Alert></div>}
      {canWriteStock && receiving && <ReceiveForm allowed={canWriteStock} partId={part.id} onDone={handleReceived} />}
      {canWriteStock && form === "adjust" && <AdjustForm allowed={canWriteStock} partId={part.id} current={quantity} onDone={handleAdjusted} />}

      {canReadHistory && <>
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <Pills value={type} onChange={setType}
          options={[{ value: "ALL", label: "전체" }, { value: "RECEIPT", label: "입고" }, { value: "USAGE", label: "사용" }, { value: "STOCK_RETURN", label: "반납" }, { value: "ADJUSTMENT", label: "조정" }]} />
        {/* 이 부품의 이력(지금 고른 구분) 전부를 CSV 로 (2026-12-03). 기술자도 자기 화면의 부품 이력은 받을 수 있다 */}
        <MovementCsvButton type={type} partId={part.id} fileHint={part.sku} disabled={loading || rows.length === 0}
          onError={setCsvError} className="sm:ml-auto" />
      </div>
      {csvError && <div className="mb-3"><Alert tone="error">{csvError}</Alert></div>}
      {error && <Alert tone="error">{error}</Alert>}
      {loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
        : <Table columns={columns} rows={rows} rowKey={(m) => m.movementId} empty="변동 이력이 없습니다." />}
      </>}
    </div>
  );
}

/**
 * 사용 중지 / 다시 사용 확인 창 (2026-12-01)
 *   active=true  : 다시 사용으로 바꿈
 *   active=false : 사용 중지. 재고가 남아 있으면 그 수량을 보여 주고 확인을 받는다 (남은 재고는 사용할 수 없게 묶임)
 */
function StatusConfirm({ partId, name, quantity, unit, active, onClose, onDone }) {
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  async function submit() {
    setError("");
    setSaving(true);
    try {
      onDone(await setPartActive(partId, active));
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open onClose={onClose} title={active ? "다시 사용" : "사용 중지"} description={name}
      footer={<><Button variant="secondary" onClick={onClose}>취소</Button>
        <Button variant={active ? "primary" : "danger"} disabled={saving} onClick={submit}>{saving ? "처리 중…" : active ? "다시 사용" : "사용 중지"}</Button></>}>
      <div className="grid gap-3 text-[13px]">
        {error && <Alert tone="error">{error}</Alert>}
        {active ? (
          <p>이 부품을 다시 사용합니다. 입고·사용·요청을 다시 할 수 있습니다. 재고 수량({quantity} {unit || "EA"})은 그대로입니다.</p>
        ) : (
          <>
            {quantity > 0 && (
              <p className="rounded-xl bg-amber-50 p-3 text-amber-800">
                재고 <b>{quantity} {unit || "EA"}</b>가 남아 있습니다. 중지하면 남은 재고도 <b>사용할 수 없습니다</b>.
                <br />남은 재고를 정리하려면 중지 전에 사용하거나, 중지 후 [재고 조정]으로 줄이세요.
              </p>
            )}
            <ul className="grid gap-1 text-fixops-muted">
              <li>· 기본 목록에서 숨겨집니다 ("비활성" 필터에서 보임)</li>
              <li>· 입고·부품 사용·부품 요청이 막힙니다</li>
              <li>· 반납·재고 조정·정보 수정은 할 수 있습니다</li>
              <li>· 기록은 지워지지 않으며, 관리자가 [다시 사용]으로 되돌릴 수 있습니다</li>
            </ul>
          </>
        )}
      </div>
    </Modal>
  );
}

/**
 * 다시 사용 요청 창 (기술자, 2026-12-02) — POST /inventory/part-requests/reactivations
 *   부품은 바로 바뀌지 않는다. 관리자가 [부품 요청 관리]에서 승인하면 다시 사용 중이 된다.
 *   이미 처리 전 요청이 있으면 서버가 409 와 이유를 돌려준다.
 */
function ReactivateRequest({ partId, name, onClose, onDone }) {
  const [reason, setReason] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  async function submit() {
    setError("");
    setSaving(true);
    try {
      onDone(await requestReactivation(partId, reason.trim()));
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open onClose={onClose} title="다시 사용 요청" description={name}
      footer={<><Button variant="secondary" onClick={onClose}>취소</Button>
        <Button disabled={saving} onClick={submit}>{saving ? "요청 중…" : "요청 보내기"}</Button></>}>
      <div className="grid gap-3 text-[13px]">
        {error && <Alert tone="error">{error}</Alert>}
        <p>관리자에게 이 부품을 다시 사용하게 해 달라고 요청합니다. 관리자가 승인하면 입고·사용·요청을 다시 할 수 있습니다.</p>
        <Field label="사유 (선택)" as="textarea" placeholder="예: 같은 모델로 교체 작업이 다시 생김" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} />
      </div>
    </Modal>
  );
}

/**
 * 재고 조정 입력칸 (D14, POST /inventory/adjustments)
 *   실사한 실제 수량을 적으면 차이(실제 - 장부)를 계산해서 보낸다. 사유 필수.
 *   멱등 키는 입력칸을 열 때 한 번 만든다 (실패 후 다시 누르면 같은 키로 재시도).
 */
function AdjustForm({ allowed, partId, current, onDone }) {
  const [actual, setActual] = useState(String(current));
  const [reason, setReason] = useState("");
  const [key] = useState(() => newOperationKey("adjust"));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const counted = Number(actual);
  const delta = Number.isInteger(counted) ? counted - current : NaN;

  async function submit(e) {
    e.preventDefault();
    setError("");
    if (!allowed) return setError("재고 조정 권한이 없습니다.");
    if (!Number.isInteger(counted) || counted < 0) return setError("실제 수량은 0 이상의 정수여야 합니다.");
    if (delta === 0) return setError("장부와 실제 수량이 같습니다. 조정할 것이 없습니다.");
    if (!reason.trim()) return setError("조정 사유를 입력해 주세요.");
    setSaving(true);
    try {
      const result = await adjustStock({ partId, quantityDelta: delta, reason: reason.trim() }, key);
      onDone(result, delta);
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={submit} className="mb-4 grid gap-3 rounded-xl border border-amber-200 bg-amber-50/40 p-4">
      {error && <Alert tone="error">{error}</Alert>}
      <div className="grid gap-3 sm:grid-cols-[160px_1fr_auto] sm:items-end">
        <Field label={`실제 수량 (장부 ${current})`} type="number" min="0" value={actual} onChange={(e) => setActual(e.target.value)} />
        <Field label="조정 사유 (필수)" placeholder="예: 11월 실사 결과 2개 부족 / 파손" value={reason} onChange={(e) => setReason(e.target.value)} />
        <Button type="submit" disabled={saving}>{saving ? "조정 중…" : "조정 확정"}</Button>
      </div>
      <p className="text-[12px] text-fixops-muted">
        차이 <b className={delta > 0 ? "text-fixops-primary" : delta < 0 ? "text-fixops-danger" : ""}>{Number.isNaN(delta) ? "—" : `${delta > 0 ? "+" : ""}${delta}`}</b>
        만큼 원장에 "조정"으로 남습니다. 기존 기록은 바뀌지 않습니다.
      </p>
    </form>
  );
}

/**
 * 창 안의 입고 입력칸 (POST /inventory/receipts)
 * 멱등 키는 입력칸을 열 때 한 번 만들고, 실패 후 다시 누르면 같은 키로 재시도한다 (두 번 입고 방지).
 */
function ReceiveForm({ allowed, partId, onDone }) {
  const [form, setForm] = useState({ quantity: 1, note: "" });
  const [key] = useState(() => newOperationKey("receipt"));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  async function submit(e) {
    e.preventDefault();
    setError("");
    if (!allowed) return setError("입고 권한이 없습니다.");
    const qty = Number(form.quantity);
    if (!Number.isInteger(qty) || qty < 1) return setError("입고 수량은 1 이상이어야 합니다.");
    setSaving(true);
    try {
      const result = await receiveStock({ partId, quantity: qty, note: form.note }, key);
      onDone(result, qty);   // 성공하면 입력칸이 닫히고, 다음에 열 때 새 키가 만들어진다
    } catch (err) {
      setError(inventoryErrorMessage(err));   // 같은 키 유지 → 다시 누르면 재시도
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={submit} className="mb-4 grid gap-3 rounded-xl border border-fixops-border bg-fixops-background p-4">
      {error && <Alert tone="error">{error}</Alert>}
      <div className="grid gap-3 sm:grid-cols-[140px_1fr_auto] sm:items-end">
        <Field label="입고 수량" type="number" min="1" value={form.quantity} onChange={set("quantity")} />
        <Field label="메모" placeholder="예: 11월 정기 입고" value={form.note} onChange={set("note")} />
        <Button type="submit" disabled={saving}>{saving ? "입고 중…" : "입고 등록"}</Button>
      </div>
    </form>
  );
}
