import { useOrganization } from "../../member/OrganizationProvider";
import { usageCapabilities, canReturnOwnUsage } from "../inventoryPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Field, Modal } from "../../../components/ui";
import { currentMemberId, inventoryErrorMessage, newOperationKey, returnUsage } from "../inventoryApi";

/**
 * 반납 (D14 보상 원장) — 사용한 부품이 실제로 돌아왔을 때, 그 사용을 기록한 본인이 확정한다.
 *   POST /inventory/returns → 재고 +, 원장 STOCK_RETURN. 사용 기록은 그대로 두고 반납 합계로 계산한다.
 *   멱등 키는 창을 열 때 한 번 만든다. 실패 후 다시 누르면 같은 키로 재시도 (두 번 반납 방지).
 */
export default function ReturnModal({ usage, onClose, onDone }) {
  const caps=usageCapabilities(useOrganization());
  const allowed=canReturnOwnUsage(usage,currentMemberId(),caps);
  const [quantity, setQuantity] = useState(usage.returnable);
  const [reason, setReason] = useState("");
  const [key] = useState(() => newOperationKey("return"));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  async function submit() {
    setError("");
    if (!allowed) return setError("본인이 기록한 사용만 반납할 수 있습니다.");
    const qty = Number(quantity);
    if (!Number.isInteger(qty) || qty < 1 || qty > usage.returnable) return setError(`1 ~ ${usage.returnable}개 사이로 입력해 주세요.`);
    setSaving(true);
    try {
      const r = await returnUsage({ usageId: usage.usageId, quantity: qty, reason: reason.trim() }, key);
      onDone(r, qty);
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open onClose={onClose} title="부품 반납" description={`WO-${usage.workOrderId} · ${usage.partName}`}
      footer={<><Button variant="secondary" onClick={onClose}>취소</Button><Button disabled={saving || !allowed} onClick={submit}>{saving ? "반납 중…" : "반납 확정"}</Button></>}>
      <div className="grid gap-4">
        {error && <Alert tone="error">{error}</Alert>}
        <p className="rounded-xl bg-fixops-background p-3 text-[13px]">
          사용 <b>{usage.quantity}</b> · 이미 반납 <b>{usage.returned}</b> · 반납 가능 <b className="text-fixops-primary">{usage.returnable}</b>
        </p>
        <Field label="반납 수량" type="number" min="1" max={usage.returnable} value={quantity} onChange={(e) => setQuantity(e.target.value)} />
        <Field label="사유 (선택)" placeholder="예: 작업 취소로 사용하지 않음" value={reason} onChange={(e) => setReason(e.target.value)} />
        <p className="text-[11px] text-fixops-muted">부품이 실제로 창고에 돌아온 뒤에 확정하세요. 확정하면 재고가 늘어나고 기록은 지울 수 없습니다.</p>
      </div>
    </Modal>
  );
}

/** [반납] 버튼을 보일지: 내가 기록한 사용이고, 아직 반납할 수량이 남았을 때 */
export const canReturn = (u) => u.returnable > 0 && u.usedById != null && String(u.usedById) === String(currentMemberId());

/** 사용 수량 칸: "3" 또는 "3 (반납 1)" */
export function UsedQuantity({ usage }) {
  return <span>{usage.quantity}{usage.returned > 0 && <span className="ml-1 text-[12px] text-fixops-muted">(반납 {usage.returned})</span>}</span>;
}
