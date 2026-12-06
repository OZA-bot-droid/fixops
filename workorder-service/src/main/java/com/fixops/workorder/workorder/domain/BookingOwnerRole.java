package com.fixops.workorder.workorder.domain;

// 방문 예약을 생성할 수 있는 조직 역할
public enum BookingOwnerRole {

    // 관리자가 생성한 직접 작업지시
    ADMIN,

    // 개인 세대 신고
    USER,

    // 공용시설 및 공장 신고
    TECHNICIAN;

    // 방문 예약 필수 여부
    public boolean requiresBooking() {

        return this == ADMIN || this == USER;
    }
}