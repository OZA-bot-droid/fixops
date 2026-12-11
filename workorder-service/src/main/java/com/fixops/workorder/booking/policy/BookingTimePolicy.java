package com.fixops.workorder.booking.policy;

import com.fixops.workorder.booking.config.BookingProperties;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;


@Component
@RequiredArgsConstructor
public class BookingTimePolicy {

    private final BookingProperties bookingProperties;

    private final BookingCalendarPolicy calendarPolicy;


    // 방문 가능 날짜 범위 검증
    public void validateDate(LocalDate date, Instant now) {

        if (date == null || now == null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 업무 기준 시간대로 오늘 날짜 계산
        LocalDate today = now.atZone(bookingProperties.getTimeZone()).toLocalDate();

//        // 당일 예약 불가: 내일부터 예약 가능
//        LocalDate firstDate = today.plusDays(1);

        // 당일 예약 허용: 오늘부터 예약 가능
        LocalDate firstDate = today;

        // 최대 예약 가능 날짜
        LocalDate lastDate = today.plusDays(bookingProperties.getMaxAdvanceDays());

        // 과거 날짜 또는 최대 예약 범위 초과
        if (date.isBefore(firstDate) || date.isAfter(lastDate)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }


    // =====================================
    // 방문 소요 시간 검증
    // =====================================

    public void validateDuration(long durationMinutes) {

        if (durationMinutes

                < bookingProperties.getMinimumDurationMinutes()

                || durationMinutes

                > bookingProperties.getMaximumDurationMinutes()) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 후보 생성 단위와 소요 시간의 일치 여부
        if (durationMinutes

                % bookingProperties.getSlotIntervalMinutes()

                != 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }


    // =====================================
    // 실제 방문 시작·종료 시각 검증
    // =====================================

    public void validateVisitWindow(Instant startAt, Instant endAt, Instant now) {

        // 1. 필수값 및 시간 순서 검증
        if (startAt == null

                || endAt == null

                || now == null

                || !startAt.isBefore(endAt)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 2. 업무 시간대로 변환
        ZonedDateTime localStart = startAt

                .atZone(bookingProperties.getTimeZone());


        ZonedDateTime localEnd = endAt

                .atZone(bookingProperties.getTimeZone());


        LocalDate visitDate = localStart.toLocalDate();


        // 3. 예약 가능 날짜 범위 확인
        validateDate(visitDate, now);


        // 4. 시작 날짜와 종료 날짜 동일 여부
        if (!visitDate.equals(localEnd.toLocalDate())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 5. 분 단위 예약인지 확인
        if (localStart.getSecond() != 0

                || localStart.getNano() != 0

                || localEnd.getSecond() != 0

                || localEnd.getNano() != 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        LocalTime startTime = localStart.toLocalTime();

        LocalTime endTime = localEnd.toLocalTime();


        // 6. 업무 시간 범위 확인
        LocalTime businessStart = bookingProperties.getBusinessStartTime();

        LocalTime businessEnd = bookingProperties.getBusinessEndTime();


        if (startTime.isBefore(businessStart)

                || endTime.isAfter(businessEnd)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 7. 후보 생성 간격에 맞는 시작 시각인지 확인
        long minutesFromOpening = Duration.between(

                businessStart,

                startTime

        ).toMinutes();


        if (minutesFromOpening

                % bookingProperties.getSlotIntervalMinutes()

                != 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 8. 실제 방문 소요 시간 확인
        long durationMinutes = Duration.between(

                startAt,

                endAt

        ).toMinutes();


        validateDuration(durationMinutes);


        // 9. 주말 및 공휴일 제한 확인
        BookingCalendarPolicy.ClosedDayReason closedDay =

                calendarPolicy.getClosedDayReason(visitDate, now);


        if (closedDay != null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }
}