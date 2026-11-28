package com.fixops.workorder.booking.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;


public record AvailabilityResponseDTO(

        // 대상 작업지시 ID
        Long workOrderId,

        // 	현재 배정된 기술자 ID
        Long technicianId,

        // 조회 날짜
        LocalDate date,

        // 	업무 기준 시간대
        String timeZone,

        // 	방문 희망 소요 시간
        int durationMinutes,

        // 후보 생성 간격
        int slotIntervalMinutes,

        // 	후보 조회 기준 시각
        Instant checkedAt,

        //	방문 시간 후보 목록
        List<AvailableSlotDTO> slots,

        // 	예약 후보가 없는 경우 사유
        String unavailableReason

) {
}