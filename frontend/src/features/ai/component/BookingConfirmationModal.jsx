import { useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Alert, Button, Field, Modal, StatusBadge } from "../../../components/ui/index.jsx";
import { bookingConfirmationApi as api } from "../api/bookingConfirmationApi.js";

const localTime = (value) => new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", dateStyle: "short", timeStyle: "short",
}).format(new Date(value));
const localHour = (value) => new Intl.DateTimeFormat("en-GB", {
  timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
}).format(new Date(value));
const errorMessage = (err) => err?.response?.data?.error?.message || "요청을 처리하지 못했습니다.";

export default function BookingConfirmationModal({ organizationId, complexId, initial, onClose }) {
  const [operation, setOperation] = useState(initial?.operation || "create_schedule");
  const [workOrderId, setWorkOrderId] = useState(initial?.workOrderId || "");
  const [scheduleId, setScheduleId] = useState(initial?.scheduleId || "");
  const [date, setDate] = useState(initial?.date || "");
  const [reason, setReason] = useState("");
  const [slots, setSlots] = useState([]);
  const [slot, setSlot] = useState("");
  const [proposal, setProposal] = useState(null);
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef(false);
  const scope = { complex_id: complexId == null ? null : Number(complexId) };
  const create = operation === "create_schedule";
  const validId = (value) => /^[1-9]\d{0,18}$/.test(value);

  function clearSlots() {
    setSlots([]);
    setSlot("");
    setError("");
  }
  function close() {
    if (!pending.current) onClose();
  }
  async function run(action, isConfirm = false) {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    setError("");
    try {
      await action();
    } catch (err) {
      if (isConfirm) {
        setResult({ state: "UNKNOWN" });
      } else {
        setError(errorMessage(err));
      }
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }
  function loadSlots() {
    clearSlots();
    return run(async () => {
      const data = await api.slots(organizationId, {
        ...scope, work_order_id: workOrderId, date,
      });
      setSlots(data.slots);
      const preferred = data.slots.find((item) => localHour(item.startAt) === initial?.preferredTime);
      if (preferred) setSlot(preferred.startAt);
      if (!data.slots.length) setError("예약 가능한 시간이 없습니다.");
    });
  }
  function prepare(event) {
    event.preventDefault();
    return run(async () => {
      const body = create
        ? { ...scope, operation, work_order_id: workOrderId, date, start_at: slot, reason: reason || null }
        : { ...scope, operation, schedule_id: scheduleId, reason };
      setProposal(await api.prepare(organizationId, body));
    });
  }
  function confirm() {
    if (!proposal || result) return;
    if (Date.parse(proposal.expiresAt) <= Date.now()) {
      setError("확인 요청이 만료되었습니다. 다시 조회해 주세요.");
      setProposal(null);
      return;
    }
    return run(async () => {
      setResult(await api.confirm(organizationId, proposal.proposalId, scope.complex_id));
    }, true);
  }
  return createPortal(
    <Modal open title="방문 예약 확인" onClose={close}
      description="AI 채팅과 별도로 예약 내용을 확인합니다. 최종 확인 전에는 실제 예약이 변경되지 않습니다.">
      <div className="grid gap-4 max-h-[60vh] overflow-y-auto">
        {result ? (
          <>
            {result.state === "SUCCEEDED" && result.receipt ? (
              <Alert tone="success">
                예약 처리 완료 · 예약 번호 {result.receipt.scheduleId} · <StatusBadge status={result.receipt.status}/>
              </Alert>
            ) : result.state === "FAILED" ? (
              <Alert tone="error">예약 요청이 거부되었습니다. 업무 화면에서 현재 상태를 확인해 주세요.</Alert>
            ) : (
              <Alert tone="warning">처리 결과를 확인할 수 없습니다. 중복 실행하지 말고 예약 관리 화면에서 실제 예약 상태를 먼저 확인해 주세요.</Alert>
            )}
            <Button onClick={close}>닫기</Button>
          </>
        ) : proposal ? (
          <>
            <Alert tone="warning">아래 내용으로 {create ? "예약을 생성" : "예약을 취소"}합니다. 최종 확인 후 실제 데이터가 변경됩니다.</Alert>
            <dl className="grid grid-cols-[auto_1fr] gap-2 text-sm">
              <dt>작업지시 번호</dt><dd>{proposal.workOrderId}</dd>
              {proposal.scheduleId && <><dt>예약 번호</dt><dd>{proposal.scheduleId}</dd></>}
              <dt>방문 시작 (KST)</dt><dd>{localTime(proposal.startAt)}</dd>
              <dt>방문 종료 (KST)</dt><dd>{localTime(proposal.endAt)}</dd>
              <dt>사유</dt><dd className="break-all">{proposal.reason || "없음"}</dd>
              <dt>확인 만료 (KST)</dt><dd>{localTime(proposal.expiresAt)}</dd>
            </dl>
            <div className="flex justify-end gap-2">
              <Button variant="secondary" disabled={busy} onClick={() => {setProposal(null); clearSlots();}}>이전</Button>
              <Button variant={create ? "primary" : "danger"} disabled={busy} onClick={confirm}>
                {busy ? "처리 중..." : create ? "예약 생성 최종 확인" : "예약 취소 최종 확인"}
              </Button>
            </div>
          </>
        ) : (
          <form onSubmit={prepare} className="grid gap-4">
            <div className="flex gap-2">
              <Button variant={create ? "primary" : "secondary"} disabled={busy}
                onClick={() => {setOperation("create_schedule"); clearSlots();}}>예약 생성</Button>
              <Button variant={!create ? "primary" : "secondary"} disabled={busy}
                onClick={() => {setOperation("cancel_schedule"); clearSlots();}}>예약 취소</Button>
            </div>
            {create ? (
              <>
                <Field label="작업지시 번호" inputMode="numeric" value={workOrderId}
                  onChange={(e) => {setWorkOrderId(e.target.value); clearSlots();}} disabled={busy} required/>
                <Field label="방문 날짜 (KST)" type="date" value={date}
                  onChange={(e) => {setDate(e.target.value); clearSlots();}} disabled={busy} required/>
                <Button variant="secondary" disabled={busy || !validId(workOrderId) || !date}
                  onClick={loadSlots}>방문 가능 시간 조회</Button>
                {slots.length > 0 && (
                  <label className="grid gap-2 text-sm font-semibold">
                    방문 시간 (KST)
                    <select className="rounded-lg border p-3" value={slot}
                      onChange={(e) => setSlot(e.target.value)} disabled={busy} required>
                      <option value="">시간 선택</option>
                      {slots.map((item) => (
                        <option key={item.startAt} value={item.startAt}>
                          {localTime(item.startAt)} ~ {localTime(item.endAt)}
                        </option>
                      ))}
                    </select>
                  </label>
                )}
              </>
            ) : (
              <Field label="예약 번호 (작업지시 번호 아님)" inputMode="numeric" value={scheduleId}
                onChange={(e) => setScheduleId(e.target.value)} disabled={busy} required/>
            )}
            <Field label={create ? "방문 사유 (선택)" : "취소 사유 (필수)"} as="textarea"
              value={reason} maxLength={1000} onChange={(e) => setReason(e.target.value)} disabled={busy} required={!create}/>
            <div className="flex justify-end gap-2">
              <Button variant="secondary" disabled={busy} onClick={close}>닫기</Button>
              <Button type="submit" disabled={busy || (create ? !validId(workOrderId) || !slot : !validId(scheduleId) || !reason.trim())}>
                {busy ? "조회 중..." : "예약 내용 확인"}
              </Button>
            </div>
          </form>
        )}
        {error && <Alert tone="error">{error}</Alert>}
      </div>
    </Modal>, document.body,
  );
}
