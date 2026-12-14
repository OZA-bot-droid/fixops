import { useMemo, useState } from "react";
import { AnimatedAccordion } from "../components/AnimatedAccordion";
import { ACTIVE } from "../utils/constants";
import { formatTime } from "../utils/dateTime";
import { calendarDayEvents, formatCalendarDate } from "../utils/calendarUtils";

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];
const weekday = (date) => new Date(`${date}T00:00:00Z`).getUTCDay();

function dayInfo(date, closedDays) {
  const day = weekday(date);
  const holiday = closedDays.get(date);
  return {
    day,
    holiday,
    closed: Boolean(holiday) || day === 0 || day === 6,
  };
}

// 기존 캘린더와 동일한 상태 색상 및 경고 우선순위
function eventStyle(row) {
  if (row.overdue)
    return { label: "예정 시간 초과", card: "bg-red-100 text-red-700" };
  if (row.delayRisk)
    return { label: "방문 지연 가능", card: "bg-orange-100 text-orange-800" };
  if (row.status === "CONFIRMED")
    return { label: "확정 예약", card: "bg-blue-50 text-blue-700" };
  return { label: "협의 중", card: "bg-amber-50 text-amber-800" };
}

function DateCell({ date, selected, today, count, closedDays, onSelect }) {
  const { day, holiday, closed } = dayInfo(date, closedDays);
  const isToday = date === today;
  const isHoliday = holiday?.reason === "HOLIDAY";

  return (
    <button
      type="button"
      aria-pressed={selected}
      aria-current={isToday ? "date" : undefined}
      aria-label={`${formatCalendarDate(date)} (${WEEKDAYS[day]}), 예약 ${count}건${closed ? `, ${holiday?.name || "예약 불가"}` : ""}`}
      onClick={() => onSelect(date)}
      className={`flex min-h-12 min-w-0 flex-col items-center justify-center gap-1 rounded-lg border px-0.5 py-1 text-xs focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-blue-600 ${
        selected
          ? "border-blue-600 bg-blue-600 text-white"
          : `${isToday ? "border-blue-500 ring-1 ring-inset ring-blue-500" : "border-fixops-border"} ${
              isHoliday
                ? "bg-red-50 text-fixops-danger"
                : day === 0
                  ? "bg-fixops-background text-fixops-danger"
                  : day === 6
                    ? "bg-fixops-background text-fixops-primary"
                    : closed
                      ? "bg-fixops-background text-fixops-muted"
                      : "bg-white text-fixops-text"
            }`
      }`}
    >
      <span className="font-semibold">{Number(date.slice(8))}</span>
      {count > 0 ? (
        <span className={`rounded-full px-1 text-[10px] font-semibold tabular-nums ${selected ? "bg-white text-blue-700" : "bg-blue-100 text-blue-700"}`}>
          {count > 99 ? "99+" : count}
        </span>
      ) : (
        <span aria-hidden="true" className="h-[15px]" />
      )}
    </button>
  );
}

export function MobileCalendar({
  anchor,
  view,
  days,
  rows,
  today,
  closedDays,
  onSelect,
  onOpen,
}) {
  const [monthListExpanded, setMonthListExpanded] = useState(false);

  // 같은 날짜의 예약은 시간순으로 표시한다.
  // 자정을 넘기는 예약은 기존 주/일간 시간표와 같이 해당 날짜마다 조회한다.
  const eventsByDay = useMemo(() => {
    const active = rows.filter((row) => ACTIVE.includes(row.status));
    return new Map(
      days.map((date) => [
        date,
        calendarDayEvents(date, active).sort(
          (a, b) =>
            a.start - b.start ||
            a.end - b.end ||
            String(a.row.id).localeCompare(String(b.row.id)),
        ),
      ]),
    );
  }, [days, rows]);

  const events = eventsByDay.get(anchor) ?? [];
  const { day, holiday, closed } = dayInfo(anchor, closedDays);
  const headings =
    view === "week" ? [...WEEKDAYS.slice(1), WEEKDAYS[0]] : WEEKDAYS;

  const dateTitle = (
    <>
      {formatCalendarDate(anchor, false)} ({WEEKDAYS[day]})
      {anchor === today && (
        <span className="ml-2 rounded bg-blue-600 px-1.5 py-0.5 text-[10px] text-white">
          오늘
        </span>
      )}
    </>
  );

  const countLabel = (
    <span className="text-xs text-fixops-muted" aria-live="polite">
      예약 {events.length}건 · KST
    </span>
  );

  const closedNotice = closed ? (
    <span className="block rounded-lg bg-red-50 px-3 py-2 text-xs text-fixops-danger">
      {holiday?.name ? `${holiday.name} · ` : ""}예약 불가
    </span>
  ) : null;

  const reservationList = (
    <>
      {!events.length && (
        <p className="rounded-lg border border-fixops-border p-4 text-center text-sm text-fixops-muted">
          등록된 일정 없음
        </p>
      )}

      {events.map(({ row, start, end }) => {
        const { label, card } = eventStyle(row);
        return (
          <button
            key={row.id}
            type="button"
            onClick={() => onOpen(row.id)}
            className={`grid min-w-0 gap-1.5 rounded-lg border border-current/15 p-3 text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 ${card}`}
          >
            <div className="flex min-w-0 flex-wrap items-center justify-between gap-1">
              <span className="text-sm font-semibold tabular-nums">
                {start === 0 ? "00:00" : formatTime(row.startAt)} ~{" "}
                {end === 1440 ? "24:00" : formatTime(row.endAt)}
              </span>
              <span className="text-xs font-medium">{label}</span>
            </div>
            <span className="min-w-0 text-sm font-medium break-words">
              {row.workOrderTitle || `#${row.workOrderId}`}
            </span>
          </button>
        );
      })}
    </>
  );

  return (
    <div className="grid min-w-0 gap-4">
      {view !== "day" && (
        <div className="grid min-w-0 grid-cols-7 gap-1">
          {headings.map((label) => (
            <div
              key={label}
              className={`py-1 text-center text-xs font-semibold ${
                label === "일"
                  ? "text-fixops-danger"
                  : label === "토"
                    ? "text-fixops-primary"
                    : "text-fixops-muted"
              }`}
            >
              {label}
            </div>
          ))}
          {view === "month" &&
            Array.from({ length: weekday(days[0]) }, (_, i) => (
              <div key={`blank-${i}`} aria-hidden="true" />
            ))}
          {days.map((date) => (
            <DateCell
              key={date}
              date={date}
              selected={date === anchor}
              today={today}
              count={eventsByDay.get(date)?.length ?? 0}
              closedDays={closedDays}
              onSelect={onSelect}
            />
          ))}
        </div>
      )}

      <section className="grid min-w-0 gap-3" aria-label="선택한 날짜의 예약 일정">
        {view === "month" ? (
          <AnimatedAccordion
            expanded={monthListExpanded}
            onToggle={() => setMonthListExpanded((expanded) => !expanded)}
            summary={
              <span className="grid min-w-0 flex-1 gap-2">
                <span className="flex min-w-0 flex-wrap items-center justify-between gap-2">
                  <span className="min-w-0 text-sm font-bold">{dateTitle}</span>
                  {countLabel}
                </span>
                {closedNotice}
              </span>
            }
          >
            <div className="grid min-w-0 gap-3 px-3 pb-3">
              {reservationList}
            </div>
          </AnimatedAccordion>
        ) : (
          <>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="min-w-0 text-sm font-bold">{dateTitle}</h3>
              {countLabel}
            </div>
            {closedNotice}
            {reservationList}
          </>
        )}
      </section>
    </div>
  );
}
