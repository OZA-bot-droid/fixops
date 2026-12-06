package com.fixops.workorder.booking.dto;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import java.time.Instant;

// 내 신고 예약 이력 모달 전용 DTO
public record ReportBookingHistoryDTO(Long id, MaintenanceScheduleStatus status, Instant startAt, Instant endAt) {

    public static ReportBookingHistoryDTO fromEntity(MaintenanceSchedule schedule) {

        return new ReportBookingHistoryDTO(schedule.getId(), schedule.getStatus(), schedule.getStartAt(), schedule.getEndAt());
    }
}