import { orders } from "../api/workOrderApi";
import { useQuery } from "../hooks/useQuery";
import { formatDate } from "../utils/dateTime";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { State } from "../components/State";
import { memberName } from "../utils/displayNames";
import { useState } from "react";
import { Button } from "../../../components/ui";
import { sameId } from "../utils/ids";
import { Pager } from "../components/Pager";

const SCHEDULE_PAGE_SIZE = 5;

export function OrderHistory({ id, tab, ctx, goBooking }) {
  const [page, setPage] = useState(0);
  const q = useQuery(`${id}:${tab}`, (signal) =>
    tab === "history"
      ? orders.history(id, signal)
      : tab === "assignments"
        ? orders.assignments(id, signal)
        : orders.schedules(id, signal),
  );

  const columns =
    tab === "history"
      ? // 1. 상태 이력
        [
          ["변경 전", (r) => <State value={r.fromStatus} />],

          ["변경 후", (r) => <State value={r.toStatus} />],

          ["변경자", (r) => r.changedByName || memberName(ctx, r.changedBy)],

          ["시각", (r) => formatDate(r.createdAt)],
        ]
      : tab === "assignments"
        ? // 2. 배정 이력
          [
            [
              "기존 기술자",
              (r) =>
                r.fromTechnicianId != null
                  ? r.fromTechnicianName || memberName(ctx, r.fromTechnicianId)
                  : "미배정",
            ],

            [
              "변경 기술자",
              (r) =>
                r.toTechnicianId != null
                  ? r.toTechnicianName || memberName(ctx, r.toTechnicianId)
                  : "미배정",
            ],

            ["변경자", (r) => r.changedByName || memberName(ctx, r.changedBy)],

            ["시각", (r) => formatDate(r.createdAt)],
          ]
        : // 3. 예약 이력
          [
            ["예약 번호", (r) => `#${r.id}`],

            ["방문 시작", (r) => formatDate(r.startAt)],

            ["방문 종료", (r) => formatDate(r.endAt)],

            [
              "기술자",
              (r) => r.technicianName || memberName(ctx, r.technicianId),
            ],

            [
              "상세",
              (r) =>
                ctx.role === "ADMIN" ||
                (ctx.actor != null && sameId(r.technicianId, ctx.actor)) ? (
                  <Button
                    variant="ghost"
                    onClick={() => goBooking({ scheduleId: r.id })}
                  >
                    보기 →
                  </Button>
                ) : (
                  <span className="text-fixops-muted">조회 권한 없음</span>
                ),
            ],
          ];

  return (
    <QueryState query={q}>
      {(rows) => {
        const items = rows ?? [];

        const isSchedule = tab === "schedules";

        const totalPages = Math.ceil(items.length / SCHEDULE_PAGE_SIZE);

        const currentPage = Math.min(page, Math.max(0, totalPages - 1));

        const visibleRows = isSchedule
          ? items.slice(
              currentPage * SCHEDULE_PAGE_SIZE,
              (currentPage + 1) * SCHEDULE_PAGE_SIZE,
            )
          : items;

        return (
          <>
            <Table rows={visibleRows} columns={columns} />

            {isSchedule && items.length > 0 && (
              <Pager
                data={{
                  totalElements: items.length,
                  totalPages,
                }}
                page={currentPage}
                setPage={setPage}
              />
            )}
          </>
        );
      }}
    </QueryState>
  );
}
