import { useState } from "react";

import { Alert, Button } from "../../../components/ui";

import { reports } from "../api/reportApi";

import { useQuery } from "../hooks/useQuery";

import { QueryState } from "../components/QueryState";
import { Info } from "../components/Info";
import { State } from "../components/State";
import { ReportBookingState } from "../components/ReportBookingState";

import { ReportBookingHistory } from "./ReportBookingHistory";

import { formatVisitRange } from "../utils/bookingHistory";

// 예약 주체 표시명
const BOOKING_OWNER_LABELS = {
  ADMIN: "관리자",
  USER: "신고자 본인",
  TECHNICIAN: "담당 기술자",
};

// 예상 방문 소요시간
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
  // 예약 정보 조회
  const q = useQuery(item.id, (signal) => reports.context(item.id, signal));

  // 예약 이력 모달 상태
  const [historyOpen, setHistoryOpen] = useState(false);

  return (
    <>
      <QueryState query={q}>
        {(c) => {
          // 현재 활성 예약
          const hasActiveSchedule = c.activeScheduleId != null;

          // 현재 또는 최근 예약
          const hasDisplaySchedule = c.displayScheduleId != null;

          // 신규 방문 예약 가능 여부
          const canBook =
            !hasActiveSchedule &&
            c.canRequestBooking &&
            c.bookingOwnerRole === "USER";

          // 재예약 필요 여부
          const needsRebooking =
            canBook && c.bookingState === "REBOOKING_REQUIRED";

          // 전체 예약 이력 건수
          const historyCount = c.scheduleHistoryCount ?? 0;

          // 안내 메시지
          let notice = null;

          if (needsRebooking) {
            notice =
              c.displayScheduleStatus === "CANCELLED"
                ? "방문 예약이 취소되었습니다. 새로운 일정을 선택해 주세요."
                : "이전 예약이 종료되었습니다. 새로운 일정을 선택해 주세요.";
          } else if (canBook && c.bookingState === "WAITING_BOOKING") {
            notice = "담당 기술자가 배정되었습니다. 방문 일정을 선택해 주세요.";
          } else if (
            !hasActiveSchedule &&
            !canBook &&
            ![
              "WORK_COMPLETED",
              "BOOKING_UNAVAILABLE",
              "VISIT_COMPLETED",
            ].includes(c.bookingState)
          ) {
            notice = c.unavailableReason || "현재 방문 예약을 할 수 없습니다.";
          }

          return (
            <div className="grid gap-3">
              {/* 방문 예약 제목 및 현재 상태 */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="font-bold">방문 예약</h3>

                <ReportBookingState value={c.bookingState} />
              </div>

              {/* 예약 기본 정보 - 4개 항목만 유지 */}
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

                  [
                    "담당 기술자",

                    c.technicianId
                      ? c.technicianName || `#${c.technicianId}`
                      : "미배정",
                  ],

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

              {/* 현재 또는 최근 방문 일정 한 건만 표시 */}
              {hasDisplaySchedule && (
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="mb-1 text-xs text-fixops-muted">
                      {hasActiveSchedule ? "현재 방문 일정" : "최근 방문 일정"}
                    </p>

                    <p className="text-sm font-medium">
                      {formatVisitRange(
                        c.displayScheduleStartAt,
                        c.displayScheduleEndAt,
                      )}
                    </p>
                  </div>

                  <State value={c.displayScheduleStatus} />
                </div>
              )}

              {/* 필요한 경우에만 안내 표시 */}
              {notice && <Alert>{notice}</Alert>}

              {/* 예약 관련 버튼 */}
              <div className="flex flex-wrap justify-end gap-2">
                {/* 예약 이력은 한 건 이상인 경우만 표시 */}
                {historyCount > 0 && (
                  <Button
                    variant="secondary"
                    onClick={() => setHistoryOpen(true)}
                  >
                    예약 이력 ({historyCount})
                  </Button>
                )}

                {/* 현재 활성 예약 상세 */}
                {hasActiveSchedule && (
                  <Button
                    onClick={() =>
                      goBooking({
                        scheduleId: c.activeScheduleId,
                      })
                    }
                  >
                    방문 예약 상세
                  </Button>
                )}

                {/* 최초 예약 또는 다시 예약 */}
                {canBook && (
                  <Button
                    onClick={() =>
                      goBooking({
                        reportId: item.id,
                      })
                    }
                  >
                    {needsRebooking ? "다시 방문 예약" : "방문 예약"}
                  </Button>
                )}
              </div>
            </div>
          );
        }}
      </QueryState>

      {/* 예약 이력 버튼을 눌렀을 때만 마운트 및 조회 */}
      {historyOpen && (
        <ReportBookingHistory
          reportId={item.id}
          onClose={() => setHistoryOpen(false)}
          onOpenSchedule={(scheduleId) =>
            goBooking({
              scheduleId,
            })
          }
        />
      )}
    </>
  );
}
