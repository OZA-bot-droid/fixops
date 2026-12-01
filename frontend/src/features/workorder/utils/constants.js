export const WORK_STATES = [
  "REPORTED",
  "ASSIGNED",
  "IN_PROGRESS",
  "COMPLETED",
  "REJECTED",
  "CANCELLED",
];
export const BOOK_STATES = [
  "PENDING",
  "COUNTER_PROPOSED",
  "CONFIRMED",
  "COMPLETED",
  "CANCELLED",
  "REJECTED",
  "EXPIRED",
];
export const ACTIVE = ["PENDING", "COUNTER_PROPOSED", "CONFIRMED"];
export const PRIORITIES = ["LOW", "MEDIUM", "HIGH", "URGENT"];
export const labels = {
  REPORTED: "접수",
  ASSIGNED: "배정 완료",
  IN_PROGRESS: "작업 중",
  COMPLETED: "완료",
  REJECTED: "반려 / 거절",
  CANCELLED: "취소",
  PENDING: "응답 대기",
  COUNTER_PROPOSED: "대체 제안",
  CONFIRMED: "확정",
  EXPIRED: "만료",
  ACCEPTED: "수락",
  SUPERSEDED: "대체됨",
  LOW: "낮음",
  MEDIUM: "보통",
  HIGH: "높음",
  URGENT: "긴급",
};
