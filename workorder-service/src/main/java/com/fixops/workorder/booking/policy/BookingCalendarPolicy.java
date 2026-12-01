package com.fixops.workorder.booking.policy;

import com.fixops.workorder.booking.config.BookingProperties;
import com.fixops.workorder.booking.config.HolidayApiProperties;

import com.fixops.workorder.booking.holiday.repository.HolidaySyncMonthRepository;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;

@Component
@RequiredArgsConstructor
public class BookingCalendarPolicy {

    private final BookingProperties bookingProperties;

    private final HolidayApiProperties holidayApiProperties;

    private final HolidaySyncMonthRepository holidaySyncMonthRepository;

    public ClosedDayReason getClosedDayReason(LocalDate date, Instant now) {

        if (date == null || now == null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 1. 주말 여부 확인
        DayOfWeek dayOfWeek = date.getDayOfWeek();

        boolean weekend = dayOfWeek == DayOfWeek.SATURDAY

                || dayOfWeek == DayOfWeek.SUNDAY;

        // 주말 방문이 허용되지 않은 경우
        if (!bookingProperties.isAllowWeekends() && weekend) {

            return ClosedDayReason.WEEKEND;
        }

        // 2. 공휴일 방문이 허용되는 경우
        // DB 조회 없이 종료
        if (bookingProperties.isAllowHolidays()) {

            return null;
        }

        // 3. 공휴일 확인 대상 월
        LocalDate targetMonth = date.withDayOfMonth(1);

        // 4. 월별 수집 상태 및 공휴일 여부 조회
        HolidaySyncMonthRepository.CalendarState state = holidaySyncMonthRepository.findCalendarState(targetMonth,
                date).orElseThrow(() -> new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE));

        // 5. 기존 공휴일 데이터 사용 가능 시각
        Instant usableUntil = state.getLastSuccessAt()

                .plus(holidayApiProperties.getMaxStaleAge());

        // 마지막 정상 수집 후 7일 이상 경과
        if (!now.isBefore(usableUntil)) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        // 6. 공휴일 여부 확인
        if (state.getHoliday()) {

            return ClosedDayReason.HOLIDAY;
        }

        // 7. 정상 업무일
        return null;
    }

    // =====================================
    // 방문 불가 날짜 여부 확인
    // =====================================

    // 방문 불가 날짜의 사유
    public enum ClosedDayReason {

        WEEKEND,

        HOLIDAY
    }
}