import { useEffect, useState } from "react";
import { Alert, Button } from "../../../components/ui/index.jsx";

const dateLabel = (value) => new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", year: "numeric", month: "long", day: "numeric",
}).format(new Date(value));
const timeLabel = (value) => new Intl.DateTimeFormat("en-GB", {
  timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
}).format(new Date(value));

export default function BookingConfirmationCard({ card, onConfirm, onDismiss }) {
  const { proposal, result, busy } = card;
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    if (!proposal || result) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [proposal, result]);
  const expired = !proposal || Date.parse(proposal.expiresAt) <= now;
  if (card.dismissed) return null;
  if (card.error) return <Alert tone="warning">{card.error}</Alert>;
  if (!proposal) return null;

  return (
    <section aria-label="방문 예약 확인" className="mt-3 grid gap-3 rounded-xl border border-fixops-border bg-white p-4 whitespace-normal">
      <p className="font-semibold">다음 방문 예약 내용을 확인해 주세요.</p>
      <div className="grid gap-1">
        <p className="font-medium">작업지시 {proposal.workOrderId}번</p>
        <p>{dateLabel(proposal.startAt)}</p>
        <p className="text-lg font-semibold tabular-nums">
          {timeLabel(proposal.startAt)} ~ {timeLabel(proposal.endAt)} <span className="text-xs font-normal">KST</span>
        </p>
      </div>
      {result ? (
        result.state === "SUCCEEDED" && result.receipt ? (
          <Alert tone="success">예약이 완료되었습니다. 예약 번호 {result.receipt.scheduleId}</Alert>
        ) : result.state === "FAILED" ? (
          <Alert tone="error">예약이 거부되었습니다. 예약 관리 화면에서 상태를 확인해 주세요.</Alert>
        ) : (
          <Alert tone="warning">처리 결과를 확인할 수 없습니다. 다시 실행하지 말고 예약 관리 화면에서 확인해 주세요.</Alert>
        )
      ) : expired && !busy ? (
        <Alert tone="warning">확인 시간이 만료되었습니다. 방문 가능 시간을 다시 조회해 주세요.</Alert>
      ) : (
        <>
          <p className="text-xs text-fixops-muted">최종 확인 전에는 예약이 생성되지 않습니다.</p>
          <div className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={busy || expired} onClick={onConfirm}>
              {busy ? "예약 처리 중..." : "예약 최종 확인"}
            </Button>
            <Button variant="secondary" disabled={busy} onClick={onDismiss}>닫기</Button>
          </div>
        </>
      )}
    </section>
  );
}
