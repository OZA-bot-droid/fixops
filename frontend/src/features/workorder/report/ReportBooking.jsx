import { Alert, Button } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Info } from "../components/Info";

// 예약 주체 표시명
const BOOKING_OWNER_LABELS = {
  ADMIN: "관리자",
  USER: "신고자 본인",
  TECHNICIAN: "담당 기술자",
};

// 예상 방문 소요시간 표시
function formatDuration(minutes) {
  if (!Number.isInteger(minutes) || minutes <= 0) {
    return "미설정";
  }

  const hours = Math.floor(minutes / 60);
  const remainder = minutes % 60;

  if (hours === 0) {
    return `${remainder}분`;
  }

  if (remainder === 0) {
    return `${hours}시간`;
  }

  return `${hours}시간 ${remainder}분`;
}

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

              [
                "예상 방문 소요시간",
                formatDuration(c.estimatedDurationMinutes),
              ],

              [
                "예약 주체",
                BOOKING_OWNER_LABELS[c.bookingOwnerRole] || "미설정",
              ],
            ]}
          />

          {/* 활성 예약이 존재하는 경우 */}
          {c.activeScheduleId ? (
            <Button
              variant="secondary"
              onClick={() =>
                goBooking({
                  scheduleId: c.activeScheduleId,
                })
              }
            >
              방문 예약 상세
            </Button>
          ) : c.canRequestBooking && c.bookingOwnerRole === "USER" ? (
            /* 개인 세대 신고자의 신규 예약 */
            <Button
              onClick={() =>
                goBooking({
                  reportId: item.id,
                })
              }
            >
              방문 예약
            </Button>
          ) : (
            /* 예약 불가 사유 및 기술자 예약 안내 */
            <Alert>
              {c.unavailableReason || "현재 신규 방문 예약을 할 수 없습니다."}
            </Alert>
          )}
        </div>
      )}
    </QueryState>
  );
}
