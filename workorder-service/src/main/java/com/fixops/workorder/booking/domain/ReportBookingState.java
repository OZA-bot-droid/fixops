package com.fixops.workorder.booking.domain;

// 내 신고 화면에서 사용하는 예약 표시 상태
public enum ReportBookingState {

    WAITING_ASSIGNMENT,

    WAITING_BOOKING,

    NEGOTIATING,

    BOOKING_CONFIRMED,

    REBOOKING_REQUIRED,

    WAITING_TECHNICIAN_BOOKING,

    WAITING_ADMIN_BOOKING,

    VISIT_COMPLETED,

    WORK_COMPLETED,

    BOOKING_UNAVAILABLE,

    NOT_CONFIGURED
}