const states = {
  WAITING_ASSIGNMENT: ["배정 대기", "bg-slate-100 text-slate-600"],

  WAITING_BOOKING: ["예약 대기", "bg-amber-50 text-amber-700"],

  BOOKING_OPTIONAL: ["예약 선택", "bg-slate-100 text-slate-600"],

  NOT_CONFIGURED: ["예약 주체 미설정", "bg-slate-100 text-slate-600"],

  NOT_APPLICABLE: ["해당 없음", "bg-slate-100 text-slate-600"],

  PENDING: ["예약 협의 중", "bg-amber-50 text-amber-700"],

  COUNTER_PROPOSED: ["예약 협의 중", "bg-amber-50 text-amber-700"],

  CONFIRMED: ["예약 확정", "bg-emerald-50 text-emerald-700"],

  CANCELLED: ["예약 취소", "bg-red-50 text-red-700"],

  REJECTED: ["예약 거절", "bg-red-50 text-red-700"],

  EXPIRED: ["예약 만료", "bg-red-50 text-red-700"],

  COMPLETED: ["방문 완료", "bg-emerald-50 text-emerald-700"],
};

export function OrderBookingState({ summary }) {
  const [label, color] = states[summary?.state] ?? [
    "조회 불가",
    "bg-slate-100 text-slate-600",
  ];

  return (
    <span
      className={`inline-flex whitespace-nowrap rounded-full px-3 py-1 text-xs font-semibold ${color}`}
    >
      {label}
    </span>
  );
}
