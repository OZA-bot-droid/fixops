package com.fixops.workorder.booking.holiday.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ClosedDaysResponseDTO(int year, int month, boolean calendarReady, Instant lastSuccessAt, List<ClosedDay> closedDays) {
    // calendarReady는 해당 월의 공휴일 데이터가 수집되고 현재 사용할 수 있는 상태인지를 나타냄

    public record ClosedDay(LocalDate date, String reason, String name) {
    }
}