import { useEffect, useState } from "react";
import { Alert, Button } from "../../../components/ui/index.jsx";
import { cancellationReason } from "../util/bookingCard.mjs";

const dateLabel = (value) => new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", year: "numeric", month: "long", day: "numeric",
}).format(new Date(value));
const timeLabel = (value) => new Intl.DateTimeFormat("en-GB", {
  timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
}).format(new Date(value));
const panelClass = "mt-3 grid gap-3 rounded-xl border border-fixops-border bg-white p-4 whitespace-normal";

export default function BookingConfirmationCard({ card, onConfirm, onDismiss, onPrepareCancellation }) {
  const { proposal, result, busy, cancellation } = card;
  const cancel = proposal?.operation === "cancel_schedule" || Boolean(cancellation);
  const [reason, setReason] = useState(cancellation?.reason ?? "");
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    if (!proposal || result) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [proposal, result]);
  const expired = !proposal || Date.parse(proposal.expiresAt) <= now;
  if (card.dismissed) return null;
  if (card.error) return <Alert tone="warning">{card.error}</Alert>;
  if (!proposal && cancellation) {
    return (
      <section aria-label="방문 예약 취소 준비" className={panelClass}>
        <p className="font-semibold">예약 {cancellation.scheduleId}번의 취소 사유를 확인해 주세요.</p>
        <label className="grid gap-1 text-sm font-medium">
          취소 사유 (필수)
          <textarea value={reason} maxLength={1000} rows={3} disabled={busy}
            onChange={(event) => setReason(event.target.value)}
            className="w-full rounded-lg border border-fixops-border p-2" />
        </label>
        {card.draftError && <Alert tone="warning">{card.draftError}</Alert>}
        <p className="text-xs text-fixops-muted">취소할 예약을 조회합니다. 최종 확인 전에는 취소되지 않습니다.</p>
        <div className="flex flex-wrap gap-2">
          <Button variant="primary" disabled={busy || !cancellationReason(reason)}
            onClick={() => onPrepareCancellation(reason)}>{busy ? "조회 중..." : "취소 내용 확인"}</Button>
          <Button variant="secondary" disabled={busy} onClick={onDismiss}>닫기</Button>
        </div>
      </section>
    );
  }
  if (!proposal) return null;
  const sameDate = dateLabel(proposal.startAt) === dateLabel(proposal.endAt);

  return (
    <section aria-label={cancel ? "방문 예약 취소 확인" : "방문 예약 확인"} className={panelClass}>
      <p className="font-semibold">{cancel ? "다음 방문 예약을 취소하시겠습니까?" : "다음 방문 예약 내용을 확인해 주세요."}</p>
      <div className="grid gap-1">
        {cancel && <p className="font-medium">예약 {proposal.scheduleId}번</p>}
        <p className="font-medium">작업지시 {proposal.workOrderId}번</p>
        <p>{dateLabel(proposal.startAt)}</p>
        <p className="text-lg font-semibold tabular-nums">
          {timeLabel(proposal.startAt)} ~ {!sameDate && dateLabel(proposal.endAt) + " "}{timeLabel(proposal.endAt)} <span className="text-xs font-normal">KST</span>
        </p>
        {cancel && <div className="mt-1 border-t border-fixops-border pt-2">
          <p className="text-sm font-medium">취소 사유</p>
          <p className="whitespace-pre-wrap break-all">{proposal.reason}</p>
        </div>}
      </div>
      {result ? (
        result.state === "SUCCEEDED" && result.receipt ? (
          <Alert tone="success">{cancel ? "예약이 취소되었습니다." : "예약이 완료되었습니다."} 예약 번호 {result.receipt.scheduleId}</Alert>
        ) : result.state === "FAILED" ? (
          <Alert tone="error">{cancel ? "예약 취소가 거부되었습니다." : "예약이 거부되었습니다."} 예약 관리 화면에서 상태를 확인해 주세요.</Alert>
        ) : (
          <Alert tone="warning">처리 결과를 확인할 수 없습니다. 다시 실행하지 말고 예약 관리 화면에서 확인해 주세요.</Alert>
        )
      ) : expired && !busy ? (
        <Alert tone="warning">{cancel ? "확인 시간이 만료되었습니다. 취소할 예약을 다시 요청해 주세요." : "확인 시간이 만료되었습니다. 방문 가능 시간을 다시 조회해 주세요."}</Alert>
      ) : (
        <>
          <p className="text-xs text-fixops-muted">{cancel ? "최종 확인 전에는 예약이 취소되지 않습니다." : "최종 확인 전에는 예약이 생성되지 않습니다."}</p>
          <div className="flex flex-wrap gap-2">
            <Button variant={cancel ? "danger" : "primary"} disabled={busy || expired} onClick={onConfirm}>
              {busy ? "예약 처리 중..." : cancel ? "예약 취소 최종 확인" : "예약 최종 확인"}
            </Button>
            <Button variant="secondary" disabled={busy} onClick={onDismiss}>닫기</Button>
          </div>
        </>
      )}
    </section>
  );
}
