const BOOKING_STATE_CONFIG = {
  WAITING_ASSIGNMENT: {
    label: "배정 대기",
    color: "bg-slate-100 text-slate-600",
  },

  WAITING_BOOKING: {
    label: "예약 대기",
    color: "bg-blue-50 text-blue-700",
  },

  NEGOTIATING: {
    label: "일정 협의 중",
    color: "bg-amber-50 text-amber-700",
  },

  BOOKING_CONFIRMED: {
    label: "예약 확정",
    color: "bg-emerald-50 text-emerald-700",
  },

  REBOOKING_REQUIRED: {
    label: "재예약 필요",
    color: "bg-orange-50 text-orange-700",
  },

  WAITING_TECHNICIAN_BOOKING: {
    label: "기술자 예약 대기",
    color: "bg-blue-50 text-blue-700",
  },

  WAITING_ADMIN_BOOKING: {
    label: "관리자 예약 대기",
    color: "bg-blue-50 text-blue-700",
  },

  VISIT_COMPLETED: {
    label: "방문 완료",
    color: "bg-emerald-50 text-emerald-700",
  },

  WORK_COMPLETED: {
    label: "작업 완료",
    color: "bg-emerald-50 text-emerald-700",
  },

  BOOKING_UNAVAILABLE: {
    label: "예약 불가",
    color: "bg-slate-100 text-slate-600",
  },

  NOT_CONFIGURED: {
    label: "예약 정보 미설정",
    color: "bg-slate-100 text-slate-600",
  },
};

export function ReportBookingState({ value }) {
  const config = BOOKING_STATE_CONFIG[value] || {
    label: "—",
    color: "bg-slate-100 text-slate-600",
  };

  return (
    <span
      className={`inline-flex whitespace-nowrap rounded-full px-3 py-1 text-xs font-semibold ${config.color}`}
    >
      {config.label}
    </span>
  );
}
