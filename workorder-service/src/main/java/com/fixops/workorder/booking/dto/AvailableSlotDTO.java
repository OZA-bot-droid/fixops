package com.fixops.workorder.booking.dto;

import java.time.Instant;

// 예약 가능 시간 조회 DTO
public record AvailableSlotDTO(

        // 방문 시간 후보 식별값
        String slotId,

        // 	방문 가능 시작 시각
        Instant startAt,

        // 	방문 가능 종료 시각
        Instant endAt

) {
}