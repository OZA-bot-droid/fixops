package com.fixops.workorder.booking.dto;

import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ReportBookingState;

import com.fixops.workorder.report.domain.ReportStatus;

import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;

import java.time.Instant;

// 입주민 신고 상세의 예약 가능 여부 판단 DTO
public record ReportBookingContextDTO(

        Long reportId,

        ReportStatus reportStatus,

        Long workOrderId,

        String workOrderTitle,

        WorkOrderStatus workOrderStatus,

        Long technicianId,

        // 담당 기술자 이름
        String technicianName,

        // 예상 방문 소요시간
        Integer estimatedDurationMinutes,


        // 예약 생성 주체
        BookingOwnerRole bookingOwnerRole,


        // 현재 활성 예약 존재 여부
        boolean hasActiveSchedule,


        // 해당 사용자가 직접 조회 가능한 경우에만 반환
        Long activeScheduleId,


        // 신규 방문 예약 가능 여부
        boolean canRequestBooking,


        // 예약 불가 사유
        String unavailableReason,


        // 화면 표시용 예약 상태
        ReportBookingState bookingState,


        // 화면에 표시할 현재 또는 최근 예약
        Long displayScheduleId,

        MaintenanceScheduleStatus displayScheduleStatus,

        Instant displayScheduleStartAt,

        Instant displayScheduleEndAt,


        // 전체 예약 이력 건수
        long scheduleHistoryCount
) {

}