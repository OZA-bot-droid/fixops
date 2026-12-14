import { orders } from "../api/workOrderApi";
import { useQuery } from "../hooks/useQuery";
import { formatDate } from "../utils/dateTime";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { AnimatedAccordion } from "../components/AnimatedAccordion";
import { State } from "../components/State";
import { memberName } from "../utils/displayNames";
import { useState } from "react";
import { Button } from "../../../components/ui";
import { sameId } from "../utils/ids";
import { Pager } from "../components/Pager";

const SCHEDULE_PAGE_SIZE = 5;

// 모바일에서는 각 이력을 기본 접힘 아코디언으로 표시한다.
// PC 표와 같은 columns를 사용하여 항목 및 예약 상세 권한을 일치시킨다.
function HistoryCards({ rows, columns, tab }) {
  const [expandedId, setExpandedId] = useState(null);
  const summaryIndexes = tab === "schedules" ? [0, 1] : [1, 3];
  const [primaryIndex, secondaryIndex] = summaryIndexes;
  const [primaryLabel, renderPrimary] = columns[primaryIndex];
  const [secondaryLabel, renderSecondary] = columns[secondaryIndex];

  return (
    <ul className="grid min-w-0 gap-3" aria-label="작업 이력">
      {rows.map((row, index) => (
        <li key={row.id ?? index} className="min-w-0">
          <AnimatedAccordion
            expanded={expandedId === (row.id ?? index)}
            onToggle={() => {
              const key = row.id ?? index;
              setExpandedId((current) => current === key ? null : key);
            }}
            summary={
              <span className="grid min-w-0 gap-1">
                <span className="flex min-w-0 flex-wrap items-center gap-2">
                  <span className="text-xs text-fixops-muted">{primaryLabel}</span>
                  <span className="min-w-0 text-sm font-semibold [overflow-wrap:anywhere]">
                    {renderPrimary(row)}
                  </span>
                </span>
                <span className="min-w-0 text-xs text-fixops-muted [overflow-wrap:anywhere]">
                  {secondaryLabel} · {renderSecondary(row)}
                </span>
              </span>
            }
          >
            <dl className="grid gap-3 border-t border-fixops-border p-3 text-sm">
              {columns.map(([label, render], columnIndex) =>
                summaryIndexes.includes(columnIndex) ? null : (
                  <div
                    key={columnIndex}
                    className="grid min-w-0 grid-cols-[minmax(0,1fr)_minmax(0,2fr)] items-start gap-2"
                  >
                    <dt className="min-w-0 break-words text-xs font-medium text-fixops-muted">
                      {label}
                    </dt>
                    <dd className="min-w-0 [overflow-wrap:anywhere]">
                      {render(row)}
                    </dd>
                  </div>
                ),
              )}
            </dl>
          </AnimatedAccordion>
        </li>
      ))}
    </ul>
  );
}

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

          ["변경자", (r) => memberName(ctx, r.changedBy, r.changedByName)],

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
            {visibleRows.length > 0 ? (
              <div className="min-w-0 max-w-full">
                <div className="lg:hidden">
                  <HistoryCards
                    key={`${tab}:${currentPage}`}
                    rows={visibleRows}
                    columns={columns}
                    tab={tab}
                  />
                </div>
                <div className="hidden lg:block">
                  <Table rows={visibleRows} columns={columns} />
                </div>
              </div>
            ) : (
              <Table rows={visibleRows} columns={columns} />
            )}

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
