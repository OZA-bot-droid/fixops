import { Alert } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { inScope } from "../utils/ids";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";

export function ReportTarget({ ctx, reportId, children }) {
  const q = useQuery(`report:${reportId}`, async (s) => {
    const r = await reports.detail(true, reportId, s);
    if (!inScope(r, ctx.scope))
      throw new Error("현재 선택한 조직·단지의 신고가 아닙니다.");
    const c = await reports.context(reportId, s);
    return { r, c };
  });
  return (
    <QueryState query={q}>
      {({ r, c }) =>
        c.canRequestBooking && c.bookingOwnerRole === "USER" ? (
          children({
            id: c.workOrderId,

            title: c.workOrderTitle || r.workOrderTitle || r.title,

            assignedTo: c.technicianId,

            // 담당 기술자 이름 전달
            assignedToName: c.technicianName,

            estimatedDurationMinutes: c.estimatedDurationMinutes,

            // 예약 주체
            bookingOwnerRole: c.bookingOwnerRole,
          })
        ) : (
          <Alert>{c.unavailableReason || "현재 예약할 수 없습니다."}</Alert>
        )
      }
    </QueryState>
  );
}
