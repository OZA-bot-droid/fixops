import { orders } from "../api/workOrderApi";
import { useQuery } from "../hooks/useQuery";
import { formatDate } from "../utils/dateTime";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { State } from "../components/State";
import { memberName } from "../utils/displayNames";

export function OrderHistory({ id, tab, ctx, goBooking }) {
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

            ["상태", (r) => <State value={r.status} />],
          ];

  return (
    <QueryState query={q}>
      {(rows) => (
        <Table
          rows={rows ?? []}
          columns={columns}
          onOpen={
            tab === "schedules"
              ? (r) =>
                  goBooking({
                    scheduleId: r.id,
                  })
              : undefined
          }
        />
      )}
    </QueryState>
  );
}
