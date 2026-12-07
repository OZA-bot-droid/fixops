import { inScope, sameId } from "./ids";

// 방문 예약이 가능한 작업지시 상태
export const BOOKABLE_ORDER_STATES = ["ASSIGNED", "IN_PROGRESS"];

// 관리자 및 기술자의 예약 생성 가능 작업지시 여부
export function canBookOrder(ctx, order) {
  // 기본 데이터 검증
  if (!order || !ctx?.scope || ctx.actor == null) {
    return false;
  }

  // 현재 조직·단지 범위 검증
  if (!inScope(order, ctx.scope)) {
    return false;
  }

  // 작업지시 상태 검증
  if (!BOOKABLE_ORDER_STATES.includes(order.status)) {
    return false;
  }

  // 담당 기술자 존재 여부
  if (!order.assignedTo) {
    return false;
  }

  // 예상 소요시간 검증
  const duration = order.estimatedDurationMinutes;

  if (
    !Number.isInteger(duration) ||
    duration < 30 ||
    duration > 480 ||
    duration % 30 !== 0
  ) {
    return false;
  }

  // 관리자 직접 생성 작업
  if (ctx.role === "ADMIN") {
    return (
      order.bookingOwnerRole === "ADMIN" && sameId(order.reportedBy, ctx.actor)
    );
  }

  // 기술자 담당 공용시설 및 공장 작업
  if (ctx.role === "TECHNICIAN") {
    return (
      order.bookingOwnerRole === "TECHNICIAN" &&
      sameId(order.assignedTo, ctx.actor)
    );
  }

  return false;
}
