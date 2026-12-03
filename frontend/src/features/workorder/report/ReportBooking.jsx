import { Alert, Button } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Info } from "../components/Info";

export function ReportBooking({ item, goBooking }) {
  const q = useQuery(item.id, (signal) => reports.context(item.id, signal));
  return (
    <QueryState query={q}>
      {(c) => (
        <div className="grid gap-3">
          <Info
            items={[
              [
                "연결 작업지시",
                c.workOrderId
                  ? c.workOrderTitle ||
                    item.workOrderTitle ||
                    `#${c.workOrderId}`
                  : "없음",
              ],
              ["담당 기술자", c.technicianId ? `#${c.technicianId}` : "미배정"],
            ]}
          />
          {c.canRequestBooking ? (
            <Button onClick={() => goBooking({ reportId: item.id })}>
              방문 예약 요청
            </Button>
          ) : (
            <Alert>
              {c.unavailableReason ||
                "현재 신규 방문 예약을 요청할 수 없습니다."}
            </Alert>
          )}
          {c.activeScheduleId && (
            <Button
              variant="secondary"
              onClick={() => goBooking({ scheduleId: c.activeScheduleId })}
            >
              활성 예약 상세
            </Button>
          )}
        </div>
      )}
    </QueryState>
  );
}
