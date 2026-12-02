import { useMemo, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { ACTIVE } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { todayKST, monthDate, kstInstant, formatTime } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";

// 월간 목록은 실제 예약 조회 API로 필요한 모든 페이지를 조회한다. 공휴일 목록 API가 없으므로 별도 달력 공휴일 판정은 하지 않는다.
export function Calendar({ ctx, onOpen }) {
  const [month, setMonth] = useState(todayKST().slice(0, 7));
  const next = monthDate(month, 1);
  const days = new Date(
    Date.UTC(Number(next.slice(0, 4)), Number(next.slice(5)) - 1, 0),
  ).getUTCDate();
  const offset = new Date(`${month}-01T12:00:00Z`).getUTCDay();
  const q = useQuery(
    JSON.stringify([listScope(ctx), ctx.role, month]),
    async (signal) => {
      let rows = [],
        page = 0;
      do {
        const params = {
          ...listScope(ctx),
          fromAt: kstInstant(`${month}-01`, "00:00"),
          toAt: kstInstant(`${next}-01`, "00:00"),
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
        )
          break;
        if (page >= 50)
          throw new Error(
            "한 달에 조회할 수 있는 일정 수를 초과했습니다. 예약 목록을 이용하세요.",
          );
      } while (true);
      return rows;
    },
  );

  // 현재 조회 대상 연도 및 월
  const year = Number(month.slice(0, 4));
  const monthValue = Number(month.slice(5, 7));

  // 휴무일 조회
  const closedQuery = useQuery(
    JSON.stringify(["closedDays", ctx.actor, ctx.role, listScope(ctx), month]),

    (signal) =>
      bookings.closedDays(
        {
          ...listScope(ctx),
          year,
          month: monthValue,
        },
        signal,
      ),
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
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-xl font-bold">{month.replace("-", "년 ")}월</h2>
        <div className="flex gap-2">
          <Button
            variant="secondary"
            onClick={() => setMonth((m) => monthDate(m, -1))}
          >
            이전 월
          </Button>
          <Button
            variant="secondary"
            onClick={() => setMonth(todayKST().slice(0, 7))}
          >
            이번 달
          </Button>
          <Button
            variant="secondary"
            onClick={() => setMonth((m) => monthDate(m, 1))}
          >
            다음 월
          </Button>
          <Button
            variant="secondary"
            onClick={() => {
              q.reload();
              closedQuery.reload();
            }}
          >
            새로고침
          </Button>
        </div>
      </div>
      <Alert>
        확정 방문 일정과 협의 중인 예약을 표시합니다. 주말 및 공휴일에는 신규
        방문 예약이 불가능합니다.
      </Alert>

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
      <QueryState query={q}>
        {(rows) => (
          <div className="overflow-x-auto">
            <div className="grid min-w-[680px] grid-cols-7 gap-1">
              {["일", "월", "화", "수", "목", "금", "토"].map((day, index) => (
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
              ))}
              {Array.from({ length: offset }, (_, i) => (
                <div key={`blank${i}`} />
              ))}
              {Array.from({ length: days }, (_, i) => {
                // 1. 날짜 계산
                const day = `${month}-${String(i + 1).padStart(2, "0")}`;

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
                    className={`flex h-40 min-w-0 flex-col overflow-hidden rounded-lg border border-fixops-border p-2 ${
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
                          title={r.workOrderTitle}
                        >
                          {formatTime(r.startAt)}{" "}
                          {r.workOrderTitle || `#${r.workOrderId}`}
                          {/* 예정 시간 초과 표시 */}
                          {r.overdue && (
                            <span className="block">예정 시간 초과</span>
                          )}
                          {/* 방문 지연 가능성 표시 */}
                          {r.delayRisk && (
                            <span className="block">방문 지연 가능</span>
                          )}
                        </button>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </QueryState>
      {/* 캘린더 범례 */}
      <div className="flex flex-wrap items-center gap-4 text-xs text-fixops-muted">
        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-fixops-border bg-fixops-background" />
          주말
        </div>

        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded border border-red-200 bg-red-50" />
          공휴일
        </div>

        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded bg-blue-100" />
          확정 예약
        </div>

        <div className="flex items-center gap-1.5">
          <span className="h-3 w-3 rounded bg-amber-100" />
          협의 중
        </div>
      </div>
    </Card>
  );
}
