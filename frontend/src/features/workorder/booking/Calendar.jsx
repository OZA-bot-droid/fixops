import { useMemo, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { ACTIVE } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { todayKST, monthDate, kstInstant } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { CalendarTimeView } from "./CalendarTimeView";
import { calendarRange, formatCalendarTitle } from "../utils/calendarUtils";
import { CalendarDatePicker } from "./CalendarDatePicker";

// 월간 목록은 실제 예약 조회 API로 필요한 모든 페이지를 조회한다. 공휴일 목록 API가 없으므로 별도 달력 공휴일 판정은 하지 않는다.
export function Calendar({ ctx, onOpen }) {
  // 기준 날짜
  const [anchor, setAnchor] = useState(todayKST);

  // 월간 / 주간 / 일간
  const [view, setView] = useState("month");

  // 월간 캘린더에 사용하는 월
  const month = anchor.slice(0, 7);

  // 현재 선택 모드의 조회 기간
  const range = calendarRange(anchor, view);

  // 캘린더 제목
  const rangeTitle = formatCalendarTitle(anchor, view);

  // 현재 한국 시간 기준 오늘 날짜
  const today = todayKST();

  const next = monthDate(month, 1);
  const days = new Date(
    Date.UTC(Number(next.slice(0, 4)), Number(next.slice(5)) - 1, 0),
  ).getUTCDate();
  const offset = new Date(`${month}-01T12:00:00Z`).getUTCDay();
  const q = useQuery(
    JSON.stringify([
      listScope(ctx),
      ctx.actor,
      ctx.role,
      range.start,
      range.end,
    ]),

    async (signal) => {
      let rows = [];
      let page = 0;

      do {
        const params = {
          ...listScope(ctx),

          fromAt: kstInstant(range.start, "00:00"),
          toAt: kstInstant(range.end, "00:00"),

          page,
          size: 100,
          sort: "startAt,asc",
        };

        const data = assertListScope(
          await bookings.list(ctx.role, params, signal),
          params,
        );

        rows.push(...(data.content ?? []));

        page++;

        if (
          page >= data.totalPages ||
          data.last ||
          !(data.content ?? []).length
        ) {
          break;
        }

        if (page >= 50) {
          throw new Error(
            "선택한 기간에 조회할 수 있는 일정 수를 초과했습니다. 예약 목록을 이용하세요.",
          );
        }
      } while (true);

      return rows;
    },
  );

  // 현재 조회 대상 연도 및 월
  const year = Number(month.slice(0, 4));
  const monthValue = Number(month.slice(5, 7));

  // 조회 기간에 포함된 모든 월의 휴무일 조회
  const closedQuery = useQuery(
    JSON.stringify([
      "closedDays",
      ctx.actor,
      ctx.role,
      listScope(ctx),
      range.months,
    ]),

    async (signal) => {
      const data = await Promise.all(
        range.months.map((m) =>
          bookings.closedDays(
            {
              ...listScope(ctx),
              year: Number(m.slice(0, 4)),
              month: Number(m.slice(5)),
            },
            signal,
          ),
        ),
      );

      return {
        closedDays: data.flatMap((m) => m.closedDays ?? []),

        calendarReady: data.every((m) => m.calendarReady),
      };
    },
  );

  // 날짜별 휴무일 정보 변환
  const closedDays = useMemo(
    () =>
      new Map(
        (closedQuery.data?.closedDays ?? []).map((item) => [item.date, item]),
      ),

    [closedQuery.data],
  );

  return (
    <Card className="grid gap-4 p-5 sm:p-6">
      {/* 캘린더 상단 */}
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
        {/* 날짜 제목 */}
        <h2 className="min-w-0 flex-1 text-xl font-bold leading-7">
          {rangeTitle}
        </h2>

        {/* 버튼 영역 */}
        <div className="flex shrink-0 flex-wrap items-center justify-end gap-3">
          {/* 월 / 주 / 일 보기 선택 */}
          <div className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-fixops-border bg-fixops-background p-1">
            {[
              ["month", "월"],
              ["week", "주"],
              ["day", "일"],
            ].map(([key, label]) => (
              <button
                key={key}
                type="button"
                aria-pressed={view === key}
                onClick={() => setView(key)}
                className={`flex h-8 w-11 shrink-0 items-center justify-center rounded-md text-sm font-semibold ${
                  view === key
                    ? "bg-blue-600 text-white"
                    : "text-fixops-muted hover:bg-white"
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          {/* 날짜 선택 및 새로고침 */}
          <div className="flex shrink-0 items-center gap-2">
            {/* 미니 캘린더 */}
            <CalendarDatePicker value={anchor} onChange={setAnchor} />

            {/* 오늘 */}
            <Button
              type="button"
              variant="secondary"
              className="h-10 whitespace-nowrap"
              onClick={() => setAnchor(todayKST())}
            >
              오늘
            </Button>

            {/* 새로고침 */}
            <Button
              type="button"
              variant="secondary"
              className="h-10 whitespace-nowrap"
              disabled={q.loading || closedQuery.loading}
              onClick={() => {
                if (q.loading || closedQuery.loading) {
                  return;
                }

                q.reload();
                closedQuery.reload();
              }}
            >
              {q.loading || closedQuery.loading ? "조회 중…" : "새로고침"}
            </Button>
          </div>
        </div>
      </div>

      {/* 캘린더 색상 범례 */}
      <div className="flex flex-wrap items-center gap-x-5 gap-y-2 rounded-lg border border-fixops-border p-3 text-xs text-fixops-muted">
        {/* 확정 예약 */}
        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-blue-200 bg-blue-50" />
          확정 예약
        </div>

        {/* 협의 중 */}
        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-amber-200 bg-amber-50" />
          협의 중
        </div>

        {/* 예정 시간 초과 */}
        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-red-200 bg-red-100" />
          예정 시간 초과
        </div>

        {/* 방문 지연 가능 */}
        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-orange-200 bg-orange-100" />
          방문 지연 가능
        </div>
      </div>

      {closedQuery.loading && (
        <p className="text-xs text-fixops-muted">
          공휴일 정보를 조회하고 있습니다.
        </p>
      )}

      {!closedQuery.loading &&
        (closedQuery.error || !closedQuery.data?.calendarReady) && (
          <Alert>
            해당 월의 공휴일 정보가 아직 수집되지 않았거나 최신 상태가 아닙니다.
            실제 예약 가능 여부는 서버에서 확인합니다.
          </Alert>
        )}
      <div className="min-h-[600px]">
        <QueryState query={q}>
          {(rows) =>
            view !== "month" ? (
              <CalendarTimeView
                days={range.dates}
                rows={rows}
                closedDays={closedDays}
                onOpen={onOpen}
              />
            ) : (
              <div className="overflow-x-auto">
                <div className="grid min-w-[680px] grid-cols-7 gap-1">
                  {["일", "월", "화", "수", "목", "금", "토"].map(
                    (day, index) => (
                      <div
                        key={day}
                        className={`py-2 text-center text-xs font-semibold ${
                          index === 0
                            ? "text-fixops-danger"
                            : index === 6
                              ? "text-fixops-primary"
                              : "text-fixops-muted"
                        }`}
                      >
                        {day}
                      </div>
                    ),
                  )}
                  {Array.from({ length: offset }, (_, i) => (
                    <div key={`blank${i}`} />
                  ))}
                  {Array.from({ length: days }, (_, i) => {
                    // 1. 날짜 계산
                    const day = `${month}-${String(i + 1).padStart(2, "0")}`;

                    // 오늘 날짜 여부
                    const isToday = day === today;

                    // 요일 확인 (0: 일요일, 6: 토요일)
                    const dayOfWeek = new Date(`${day}T00:00:00Z`).getUTCDay();

                    // 2. 주말 및 공휴일 확인
                    const isSunday = dayOfWeek === 0;

                    const isSaturday = dayOfWeek === 6;

                    const isWeekend = isSunday || isSaturday;

                    const closedDay = closedDays.get(day);

                    const isHoliday = closedDay?.reason === "HOLIDAY";

                    // 현재 예약 정책은 주말 방문 불가
                    const isClosed = Boolean(closedDay) || isWeekend;

                    // 3. 해당 날짜의 예약 일정 조회
                    const list = rows.filter(
                      (r) =>
                        ACTIVE.includes(r.status) &&
                        new Intl.DateTimeFormat("en-CA", {
                          timeZone: "Asia/Seoul",
                          year: "numeric",
                          month: "2-digit",
                          day: "2-digit",
                        }).format(new Date(r.startAt)) === day,
                    );

                    // 4. 날짜 영역 표시
                    return (
                      <div
                        key={day}
                        aria-current={isToday ? "date" : undefined}
                        className={`flex h-40 min-w-0 flex-col overflow-hidden rounded-lg border p-2 ${
                          isToday
                            ? "border-blue-500 ring-1 ring-inset ring-blue-500"
                            : "border-fixops-border"
                        } ${
                          isHoliday
                            ? "bg-red-50"
                            : isClosed
                              ? "bg-fixops-background"
                              : "bg-white"
                        }`}
                      >
                        {/* 날짜 및 공휴일 이름 */}
                        <div className="flex shrink-0 flex-wrap items-center gap-1">
                          <span
                            className={`text-xs font-semibold ${
                              isHoliday || isSunday
                                ? "text-fixops-danger"
                                : isSaturday
                                  ? "text-fixops-primary"
                                  : "text-fixops-text"
                            }`}
                          >
                            {i + 1}
                          </span>

                          {/* 오늘 날짜 표시 */}
                          {isToday && (
                            <span className="rounded bg-blue-600 px-1.5 py-0.5 text-[10px] font-semibold text-white">
                              오늘
                            </span>
                          )}

                          {isHoliday && (
                            <span
                              className="text-[11px] font-medium text-fixops-danger"
                              title={closedDay.name}
                            >
                              {closedDay.name}
                            </span>
                          )}
                        </div>

                        {/* 예약 불가 날짜 안내 */}
                        {isClosed && (
                          <p className="mt-1 shrink-0 text-[11px] text-fixops-muted">
                            예약 불가
                          </p>
                        )}

                        {/* 기존 예약 일정은 그대로 표시 */}
                        <div className="min-h-0 flex-1 overflow-y-auto overflow-x-hidden">
                          {list.map((r) => (
                            <button
                              key={r.id}
                              type="button"
                              onClick={() => onOpen(r.id)}
                              className={`mt-1 block w-full truncate rounded px-1.5 py-1 text-left text-[11px] ${
                                r.overdue
                                  ? "bg-red-100 text-red-700"
                                  : r.delayRisk
                                    ? "bg-orange-100 text-orange-800"
                                    : r.status === "CONFIRMED"
                                      ? "bg-blue-50 text-blue-700"
                                      : "bg-amber-50 text-amber-800"
                              }`}
                              title={r.workOrderTitle || `#${r.workOrderId}`}
                            >
                              {r.workOrderTitle || `#${r.workOrderId}`}
                            </button>
                          ))}
                        </div>
                      </div>
                    );
                  })}
                </div>
              </div>
            )
          }
        </QueryState>
      </div>
    </Card>
  );
}
