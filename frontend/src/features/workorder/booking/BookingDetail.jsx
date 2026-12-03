import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { inScope, sameId } from "../utils/ids";
import { formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { State } from "../components/State";
import { Info } from "../components/Info";
import { ProposalHistory } from "./ProposalHistory";
import { BookingActionModal } from "./BookingActionModal";
import { memberName } from "../utils/displayNames";
import { useNavigate } from "react-router-dom";

export function BookingDetail({ id, ctx, onBack }) {
  const navigate = useNavigate();

  const q = useQuery(id, (s) => bookings.detail(id, s));

  const [action, setAction] = useState(null),
    [notice, setNotice] = useState(""),
    [rev, setRev] = useState(0);
  function done() {
    setAction(null);
    setNotice("예약 변경사항을 반영했습니다.");
    setRev((r) => r + 1);
    q.reload();
  }
  function close() {
    setAction(null);
    q.reload();
  }

  // 연결된 작업지시 상세로 이동
  function goWorkOrder(workOrderId) {
    if (!workOrderId) return;

    navigate(`/workorder?tab=order&id=${workOrderId}`);
  }

  return (
    <div className="grid gap-4">
      <div>
        <Button variant="secondary" onClick={onBack}>
          ← 예약 목록
        </Button>
      </div>
      {notice && <Alert tone="success">{notice}</Alert>}
      <QueryState query={q}>
        {(b) =>
          !inScope(b, ctx.scope) ? (
            <Alert tone="error">현재 업무 범위의 예약이 아닙니다.</Alert>
          ) : (
            <>
              <Card className="grid gap-5 p-6">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <p className="text-xs text-fixops-muted">BK-{b.id}</p>
                    <h2 className="text-xl font-bold">{b.workOrderTitle}</h2>
                  </div>
                  <State value={b.status} />
                </div>
                <Info
                  items={[
                    ["방문 시작 (KST)", formatDate(b.startAt)],
                    ["방문 종료 (KST)", formatDate(b.endAt)],
                    [
                      "예약 요청자",
                      b.requestedByName || memberName(ctx, b.requestedBy),
                    ],
                    [
                      "담당 기술자",
                      b.technicianName || memberName(ctx, b.technicianId),
                    ],
                    [
                      "응답 차례",
                      b.expectedResponderId
                        ? b.expectedResponderName ||
                          memberName(ctx, b.expectedResponderId)
                        : "—",
                    ],
                    [
                      "개별 응답 기한",
                      formatDate(b.currentProposal?.expiresAt),
                    ],
                    ["전체 협의 기한", formatDate(b.negotiationExpiresAt)],
                    ["확정 시각", formatDate(b.confirmedAt)],
                    ["취소 사유", b.cancellationReason],
                    ["방문 완료", formatDate(b.completedAt)],
                  ]}
                />
                {/* 예정 종료 시각 초과 안내 */}
                {b.overdue && (
                  <Alert tone="error">
                    예정된 방문 종료 시각이 지났으나 아직 완료 처리되지
                    않았습니다.
                  </Alert>
                )}

                {/* 이전 예약으로 인한 방문 지연 가능성 */}
                {b.delayRisk && (
                  <Alert>
                    담당 기술자의 이전 예약이 아직 완료되지 않았습니다. 방문이
                    지연될 수 있습니다.
                  </Alert>
                )}
                <div>
                  <p className="text-xs text-fixops-muted">현재 제안 사유</p>
                  <p className="mt-2 whitespace-pre-wrap text-sm">
                    {b.currentProposal?.reason || "없음"}
                  </p>
                </div>
                {b.responseExpired ? (
                  <Alert tone="error">
                    응답 기한이 지났습니다. 최신 예약 상태를 조회하세요.
                  </Alert>
                ) : b.canRespond ? (
                  <Alert>
                    현재 응답할 차례입니다. 수락, 거절 또는 다른 시간 제안이
                    가능합니다.
                  </Alert>
                ) : ["PENDING", "COUNTER_PROPOSED"].includes(b.status) ? (
                  <Alert>상대방의 응답을 기다리고 있습니다.</Alert>
                ) : null}
                <div className="flex flex-wrap justify-end gap-2">
                  {/* 연결 작업지시 상세 이동 */}
                  {b.workOrderId &&
                    (ctx.role === "ADMIN" ||
                      (ctx.role === "TECHNICIAN" &&
                        sameId(b.technicianId, ctx.actor))) && (
                      <Button
                        variant="secondary"
                        onClick={() => goWorkOrder(b.workOrderId)}
                      >
                        연결 작업지시 보기
                      </Button>
                    )}

                  <Button variant="secondary" onClick={q.reload}>
                    최신 정보 조회
                  </Button>
                  {b.canRespond && !b.responseExpired && (
                    <>
                      <Button
                        variant="danger"
                        onClick={() => setAction("reject")}
                      >
                        거절
                      </Button>
                      <Button
                        variant="secondary"
                        onClick={() => setAction("propose")}
                      >
                        {b.status === "COUNTER_PROPOSED"
                          ? "시간 재제안"
                          : "대체 시간 제안"}
                      </Button>
                      <Button onClick={() => setAction("accept")}>
                        제안 수락
                      </Button>
                    </>
                  )}
                  {b.canCancel && (
                    <Button
                      variant="danger"
                      onClick={() => setAction("cancel")}
                    >
                      예약 취소
                    </Button>
                  )}
                  {b.canComplete && (
                    <Button onClick={() => setAction("complete")}>
                      방문 완료
                    </Button>
                  )}
                </div>
              </Card>
              <Card className="grid gap-4 p-6">
                <h3 className="font-bold">일정 협의 이력</h3>
                <ProposalHistory key={rev} id={id} ctx={ctx} />
              </Card>
              {action && (
                <BookingActionModal
                  key={action}
                  action={action}
                  id={id}
                  b={b}
                  onClose={close}
                  onSuccess={done}
                />
              )}
            </>
          )
        }
      </QueryState>
    </div>
  );
}
