import { formatDate, formatTime } from "./dateTime";

// KST 날짜 비교
function dateKey(value) {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Seoul",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date(value));
}

// 방문 일정을 한 줄로 표시
export function formatVisitRange(startAt, endAt) {
  if (!startAt || !endAt) {
    return "—";
  }

  // 같은 날짜인 경우 종료 시간만 표시
  if (dateKey(startAt) === dateKey(endAt)) {
    return `${formatDate(startAt)} ~ ${formatTime(endAt)}`;
  }

  // 날짜가 다른 경우 전체 날짜 및 시간 표시
  return `${formatDate(startAt)} ~ ${formatDate(endAt)}`;
}
