// 날짜 계산은 KST 날짜 문자열을 기준으로 처리
const parseDate = (value) => new Date(`${value}T00:00:00Z`);

const dateKey = (date) => date.toISOString().slice(0, 10);

// 날짜 이동
export function addDays(date, delta) {
  const value = parseDate(date);

  value.setUTCDate(value.getUTCDate() + delta);

  return dateKey(value);
}

// 캘린더 이전 / 다음 이동
export function moveCalendarDate(anchor, view, delta) {
  if (view === "month") {
    const value = parseDate(`${anchor.slice(0, 7)}-01`);

    value.setUTCMonth(value.getUTCMonth() + delta);

    return dateKey(value);
  }

  return addDays(anchor, delta * (view === "week" ? 7 : 1));
}

// 조회 기간 계산
export function calendarRange(anchor, view) {
  let start = anchor;
  let end = addDays(anchor, 1);

  if (view === "month") {
    start = `${anchor.slice(0, 7)}-01`;
    end = moveCalendarDate(start, "month", 1);
  } else if (view === "week") {
    // 월요일부터 일요일까지
    start = addDays(anchor, -((parseDate(anchor).getUTCDay() + 6) % 7));

    end = addDays(start, 7);
  }

  const dates = [];

  for (let day = start; day < end; day = addDays(day, 1)) {
    dates.push(day);
  }

  return {
    start,
    end,
    dates,
    months: [...new Set(dates.map((d) => d.slice(0, 7)))],
  };
}

// 같은 시간대의 예약을 서로 다른 열에 배치
export function placeEvents(events) {
  const ends = [];

  const placed = [...events]
    .sort(
      (a, b) =>
        a.start - b.start ||
        a.end - b.end ||
        String(a.row.id).localeCompare(String(b.row.id)),
    )
    .map((event) => {
      let lane = ends.findIndex((end) => end <= event.start);

      if (lane < 0) {
        lane = ends.length;
      }

      ends[lane] = event.end;

      return {
        ...event,
        lane,
      };
    });

  return {
    events: placed,
    laneCount: Math.max(1, ends.length),
  };
}

// 날짜에 해당하는 예약과 시간 범위 계산
export function calendarDayEvents(day, rows) {
  const midnight = Date.parse(`${day}T00:00:00+09:00`);

  return rows.flatMap((row) => {
    const start = (Date.parse(row.startAt) - midnight) / 60000;

    const end = (Date.parse(row.endAt) - midnight) / 60000;

    if (
      !Number.isFinite(start) ||
      !Number.isFinite(end) ||
      end <= 0 ||
      start >= 1440 ||
      end <= start
    ) {
      return [];
    }

    return [
      {
        row,
        start: Math.max(0, start),
        end: Math.min(1440, end),
      },
    ];
  });
}

// 날짜를 한국어 형식으로 변환
// 2026-12-03 → 2026년 12월 3일
export function formatCalendarDate(date, includeYear = true) {
  const [year, month, day] = date.split("-").map(Number);

  return includeYear ? `${year}년 ${month}월 ${day}일` : `${month}월 ${day}일`;
}

// 캘린더 제목 생성
export function formatCalendarTitle(anchor, view) {
  // 월간 캘린더
  if (view === "month") {
    const [year, month] = anchor.split("-").map(Number);

    return `${year}년 ${month}월`;
  }

  // 주간 캘린더
  if (view === "week") {
    const range = calendarRange(anchor, view);

    const start = range.start;

    // 조회 종료일은 다음 주 월요일이므로 하루 빼기
    const end = addDays(range.end, -1);

    // 연도를 넘어가는 주간인지 확인
    const sameYear = start.slice(0, 4) === end.slice(0, 4);

    return (
      `${formatCalendarDate(start)} ~ ` +
      `${formatCalendarDate(end, !sameYear)}`
    );
  }

  // 일간 캘린더
  return formatCalendarDate(anchor);
}
