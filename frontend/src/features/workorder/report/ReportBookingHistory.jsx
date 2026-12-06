import { useState } from "react";

import { Button, Modal } from "../../../components/ui";

import { reports } from "../api/reportApi";

import { useQuery } from "../hooks/useQuery";

import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { Pager } from "../components/Pager";
import { State } from "../components/State";

import { formatVisitRange } from "../utils/bookingHistory";

// 모달에서 한 번에 표시할 예약 건수
const PAGE_SIZE = 5;

// 예약 이력 테이블 컬럼
const columns = [
  ["예약 번호", (r) => `BK-${r.id}`],

  ["방문 일정", (r) => formatVisitRange(r.startAt, r.endAt)],

  ["상태", (r) => <State value={r.status} />],
];

export function ReportBookingHistory({ reportId, onClose, onOpenSchedule }) {
  // 모달을 처음 열면 첫 번째 페이지 조회
  const [page, setPage] = useState(0);

  const q = useQuery(
    JSON.stringify(["report-booking-history", reportId, page]),

    (signal) =>
      reports.bookingHistory(
        reportId,
        {
          page,
          size: PAGE_SIZE,
        },
        signal,
      ),
  );

  // 기존 예약 상세 페이지 이동
  function openSchedule(schedule) {
    onClose();

    onOpenSchedule(schedule.id);
  }

  return (
    <Modal
      open
      title="방문 예약 이력"
      description="해당 신고의 전체 방문 예약 내역입니다."
      onClose={onClose}
      footer={
        <Button variant="secondary" onClick={onClose}>
          닫기
        </Button>
      }
    >
      {/* 예약 이력이 누적되어도 모달 본문 높이 제한 */}
      <div className="max-h-[45dvh] overflow-y-auto">
        <QueryState query={q}>
          {(data) => (
            <>
              <Table
                rows={data.content ?? []}
                columns={columns}
                onOpen={openSchedule}
              />

              <Pager data={data} page={page} setPage={setPage} />
            </>
          )}
        </QueryState>
      </div>
    </Modal>
  );
}
