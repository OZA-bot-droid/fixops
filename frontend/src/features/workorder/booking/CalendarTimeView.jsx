import { ACTIVE } from "../utils/constants";
import { formatTime, todayKST } from "../utils/dateTime";
import { calendarDayEvents, placeEvents } from "../utils/calendarUtils";

const HOUR_PX = 84;

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];

const timeLabel = (minute) =>
  `${String(Math.floor(minute / 60)).padStart(2, "0")}:${String(
    minute % 60,
  ).padStart(2, "0")}`;

export function CalendarTimeView({ days, rows, closedDays, onOpen }) {
  // 일간 캘린더 여부
  const isDayView = days.length === 1;

  // 주간 캘린더 여부
  const isWeekView = days.length === 7;

  // 오늘 날짜 확인
  const today = todayKST();

  const active = rows.filter((row) => ACTIVE.includes(row.status));

  // 날짜별 예약 배치
  const columns = days.map((day) => ({
    day,
    ...placeEvents(calendarDayEvents(day, active)),
  }));

  const all = columns.flatMap((column) => column.events);

  // 기본 표시 시간: 09:00~18:00
  // 기존 18시 이후 예약도 누락하지 않도록 확장
  const first = Math.min(540, ...all.map((e) => Math.floor(e.start / 60) * 60));

  const last = Math.max(1080, ...all.map((e) => Math.ceil(e.end / 60) * 60));

  const hours = Array.from(
    { length: (last - first) / 60 + 1 },
    (_, i) => first + i * 60,
  );

  const height = ((last - first) / 60) * HOUR_PX;

  // 예약이 겹치는 경우 열 너비 확장
  const widths = columns.map((column) =>
    Math.max(days.length === 1 ? 260 : 150, column.laneCount * 138),
  );

  const minWidth = 60 + widths.reduce((total, width) => total + width, 0);

  const gridTemplateColumns = `60px ${widths
    .map((w) => `minmax(${w}px, 1fr)`)
    .join(" ")}`;

  const y = (minute) => ((minute - first) / 60) * HOUR_PX;

  return (
    <div className="overflow-x-auto rounded-lg border border-fixops-border">
      <div
        className="grid"
        style={{
          minWidth,
          gridTemplateColumns,
        }}
      >
        {/* 시간대 표시 */}
        <div className="border-b border-r border-fixops-border p-2 text-xs text-fixops-muted">
          KST
        </div>

        {/* 날짜 헤더 */}
        {columns.map(({ day }) => {
          const weekday = new Date(`${day}T00:00:00Z`).getUTCDay();

          const holiday = closedDays.get(day);

          const isHoliday = holiday?.reason === "HOLIDAY";

          const closed = Boolean(holiday) || weekday === 0 || weekday === 6;

          // 오늘 날짜 여부 (주간 및 일간)
          const isToday = day === today;

          // 주간 캘린더에서만 테두리 및 배경색 강조
          const highlightToday = isWeekView && isToday;

          return (
            <div
              key={day}
              aria-current={isToday ? "date" : undefined}
              className={`relative border-b border-r border-fixops-border p-2 text-sm ${
                isHoliday
                  ? "bg-red-50"
                  : closed
                    ? "bg-fixops-background"
                    : highlightToday
                      ? "bg-blue-50"
                      : "bg-white"
              }`}
              style={
                highlightToday
                  ? {
                      boxShadow:
                        "inset 2px 0 0 #3b82f6, inset -2px 0 0 #3b82f6, inset 0 2px 0 #3b82f6",
                    }
                  : undefined
              }
            >
              <div className="flex flex-wrap items-center gap-1.5">
                <p className="font-semibold">
                  {Number(day.slice(5, 7))}월 {Number(day.slice(8, 10))}일 (
                  {WEEKDAYS[weekday]})
                </p>

                {isToday && (
                  <span className="rounded bg-blue-600 px-1.5 py-0.5 text-[10px] font-semibold text-white">
                    오늘
                  </span>
                )}
              </div>

              {closed && (
                <p className="text-xs text-fixops-danger">
                  {holiday?.name || "예약 불가"}
                </p>
              )}
            </div>
          );
        })}

        {/* 왼쪽 시간 표시 */}
        <div
          className="relative border-r border-fixops-border text-xs text-fixops-muted"
          style={{ height: height + 18 }}
        >
          {hours.map((minute) => (
            <span
              key={minute}
              className="absolute right-2"
              style={{ top: y(minute) }}
            >
              {timeLabel(minute)}
            </span>
          ))}
        </div>

        {/* 날짜별 시간표 */}
        {columns.map(({ day, events, laneCount }) => {
          const weekday = new Date(`${day}T00:00:00Z`).getUTCDay();

          const isToday = isWeekView && day === today;

          const isHoliday = closedDays.get(day)?.reason === "HOLIDAY";

          const closed = closedDays.has(day) || weekday === 0 || weekday === 6;

          return (
            <div
              key={day}
              className={`relative border-r border-fixops-border ${
                isHoliday
                  ? "bg-red-50"
                  : closed
                    ? "bg-fixops-background"
                    : isToday
                      ? "bg-blue-50/30"
                      : "bg-white"
              }`}
              style={{
                height: height + 18,

                // 왼쪽, 오른쪽, 하단 파란 테두리
                ...(isToday
                  ? {
                      boxShadow:
                        "inset 2px 0 0 #3b82f6, inset -2px 0 0 #3b82f6, inset 0 -2px 0 #3b82f6",
                    }
                  : {}),
              }}
            >
              {/* 시간 구분선 */}
              {hours.map((minute) => (
                <div
                  key={minute}
                  aria-hidden="true"
                  className="absolute inset-x-0 border-t border-fixops-border"
                  style={{ top: y(minute) }}
                />
              ))}

              {/* 예약 없는 경우 */}
              {!events.length && (
                <p className="absolute inset-x-0 top-5 text-center text-xs text-fixops-muted">
                  등록된 일정 없음
                </p>
              )}

              {/* 예약 카드 */}
              {events.map(({ row, start, end, lane }) => {
                const warning = row.overdue
                  ? "예정 시간 초과"
                  : row.delayRisk
                    ? "방문 지연 가능"
                    : "";

                const title =
                  `${formatTime(row.startAt)}~${formatTime(row.endAt)} ` +
                  `${row.workOrderTitle || `#${row.workOrderId}`}` +
                  `${warning ? ` · ${warning}` : ""}`;

                const color = row.overdue
                  ? "bg-red-100 text-red-700"
                  : row.delayRisk
                    ? "bg-orange-100 text-orange-800"
                    : row.status === "CONFIRMED"
                      ? "bg-blue-50 text-blue-700"
                      : "bg-amber-50 text-amber-800";

                return (
                  <button
                    key={row.id}
                    type="button"
                    title={title}
                    aria-label={title}
                    onClick={() => onOpen(row.id)}
                    className={`absolute z-10 flex items-center overflow-hidden rounded border border-current/15 px-2 py-1 text-left text-xs ${color}`}
                    style={{
                      top: y(start) + 1,

                      height: Math.max(1, y(end) - y(start) - 2),

                      left: `calc(${(lane * 100) / laneCount}% + 2px)`,

                      width: `calc(${100 / laneCount}% - 4px)`,
                    }}
                  >
                    {isDayView ? (
                      // 일간: 시간 → 작업 제목
                      <div className="flex min-w-0 items-center gap-3">
                        <span className="shrink-0 whitespace-nowrap font-semibold">
                          {formatTime(row.startAt)}
                          {" ~ "}
                          {formatTime(row.endAt)}
                        </span>

                        <span className="min-w-0 flex-1 truncate">
                          {row.workOrderTitle || `#${row.workOrderId}`}
                        </span>
                      </div>
                    ) : (
                      // 주간: 작업 제목만 출력
                      <span className="block truncate font-medium">
                        {row.workOrderTitle || `#${row.workOrderId}`}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>
          );
        })}
      </div>
    </div>
  );
}
