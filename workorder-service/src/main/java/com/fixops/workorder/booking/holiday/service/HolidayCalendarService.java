package com.fixops.workorder.booking.holiday.service;

import com.fixops.workorder.booking.config.BookingProperties;
import com.fixops.workorder.booking.config.HolidayApiProperties;

import com.fixops.workorder.booking.holiday.domain.PublicHoliday;
import com.fixops.workorder.booking.holiday.dto.ClosedDaysResponseDTO;
import com.fixops.workorder.booking.holiday.repository.PublicHolidayRepository;
import com.fixops.workorder.booking.holiday.repository.HolidaySyncMonthRepository;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class HolidayCalendarService {

    private final PublicHolidayRepository publicHolidayRepository;

    private final HolidaySyncMonthRepository holidaySyncMonthRepository;

    private final BookingProperties bookingProperties;

    private final HolidayApiProperties holidayApiProperties;

    private final MemberAuthorizationService authorizationService;

    private final Clock clock;


    // 월별 예약 제한 날짜 조회
    public ClosedDaysResponseDTO getClosedDays(

            int year,

            int month,

            Long organizationId,

            Long complexId,

            Long locationId,

            String bearer

    ) {

        // 1. 조회 조건 검증
        if (year < 1 || year > 9999

                || month < 1 || month > 12

                || organizationId == null

                || organizationId <= 0

                || (complexId != null && complexId <= 0)

                || (locationId != null && locationId <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 2. 기존 조직·단지·세대 접근 권한 검증
        authorizationService.requireMember(

                bearer,

                organizationId,

                complexId,

                locationId);


        // 3. 대상 월의 시작일 및 종료 범위 계산
        YearMonth targetMonth = YearMonth.of(year, month);

        LocalDate from = targetMonth.atDay(1);

        LocalDate to = targetMonth.plusMonths(1).atDay(1);

        Instant now = clock.instant();


        // 4. 월별 마지막 정상 수집 시각 조회
        Instant lastSuccessAt = holidaySyncMonthRepository

                .findLastSuccessAt(from)

                .orElse(null);


        // 5. 현재 사용 가능한 공휴일 데이터인지 확인
        boolean calendarReady = lastSuccessAt != null

                && now.isBefore(

                lastSuccessAt.plus(

                        holidayApiProperties.getMaxStaleAge()));


        // 6. 해당 월 공휴일 목록 일괄 조회
        List<PublicHoliday> holidays = publicHolidayRepository

                .findByHolidayDateGreaterThanEqualAndHolidayDateLessThanOrderByHolidayDateAsc(

                        from,

                        to);


        Map<LocalDate, String> holidayMap = new HashMap<>();


        for (PublicHoliday holiday : holidays) {

            holidayMap.put(

                    holiday.getHolidayDate(),

                    holiday.getHolidayName());
        }


        // 7. 해당 월의 주말 및 공휴일 확인
        List<ClosedDaysResponseDTO.ClosedDay> closedDays = new ArrayList<>();


        for (

                LocalDate date = from;

                date.isBefore(to);

                date = date.plusDays(1)

        ) {

            DayOfWeek dayOfWeek = date.getDayOfWeek();

            boolean saturday = dayOfWeek == DayOfWeek.SATURDAY;

            boolean sunday = dayOfWeek == DayOfWeek.SUNDAY;

            boolean weekend = saturday || sunday;


            String holidayName = holidayMap.get(date);


            // 공휴일 명칭을 우선 표시
            if (!bookingProperties.isAllowHolidays()

                    && holidayName != null) {

                closedDays.add(

                        new ClosedDaysResponseDTO.ClosedDay(

                                date,

                                "HOLIDAY",

                                holidayName));

                continue;
            }


            // 주말 예약 제한
            if (!bookingProperties.isAllowWeekends()

                    && weekend) {

                closedDays.add(

                        new ClosedDaysResponseDTO.ClosedDay(

                                date,

                                "WEEKEND",

                                saturday ? "토요일" : "일요일"));
            }
        }


        // 8. 조회 결과 반환
        return new ClosedDaysResponseDTO(

                year,

                month,

                calendarReady,

                lastSuccessAt,

                List.copyOf(closedDays));
    }
}