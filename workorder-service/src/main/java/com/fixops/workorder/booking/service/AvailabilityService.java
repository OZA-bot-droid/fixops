package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.config.BookingProperties;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import com.fixops.workorder.booking.dto.AvailableSlotDTO;
import com.fixops.workorder.booking.dto.AvailabilityResponseDTO;

import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.booking.policy.BookingCalendarPolicy;
import com.fixops.workorder.booking.policy.BookingTimePolicy;

import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;

import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import com.fixops.workorder.workorder.repository.WorkOrderRepository;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;

import java.time.temporal.ChronoUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


@Service
@RequiredArgsConstructor
public class AvailabilityService {

    private final WorkOrderRepository workOrderRepository;

    private final MaintenanceScheduleRepository scheduleRepository;

    private final BookingProperties bookingProperties;

    private final BookingTimePolicy timePolicy;

    private final BookingCalendarPolicy calendarPolicy;

    private final BookingAccessPolicy accessPolicy;

    private final Clock clock;


    // =====================================
    // 방문 예약 가능 시간 후보 조회
    // =====================================

    // REPEATABLE_READ - WorkOrder 정보, 활성 예약 여부, 공휴일 여부, 기술자 점유 시간 등을 동일한 DB 스냅샷을 기준으로 확인하기 위해 적용
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AvailabilityResponseDTO getAvailableSlots(

            Long workOrderId,

            LocalDate date,

            int durationMinutes,

            Long userId

    ) {

        // 1. 사용자 인증 정보 확인
        accessPolicy.validateActor(userId);


        // 2. WorkOrder ID 검증
        if (workOrderId == null || workOrderId <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 3. WorkOrder 조회
        WorkOrder workOrder = workOrderRepository

                .findById(workOrderId)

                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 4. 예약 요청 권한 검증
        accessPolicy.validateCreateSchedule(workOrder, userId);


        // 5. 작업지시 상태 확인
        validateWorkOrder(workOrder);


        // 6. 배정 기술자 확인
        Long technicianId = workOrder.getAssignedTo();


        // 자기 자신에게 방문 예약 요청 불가
        if (Objects.equals(technicianId, userId)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 7. 조회 기준 시각
        Instant now = clock.instant()

                .truncatedTo(ChronoUnit.MICROS);


        // 8. 날짜 및 방문 소요 시간 검증
        timePolicy.validateDate(date, now);

        timePolicy.validateDuration(durationMinutes);


        // 9. 기존 활성 예약 확인
        boolean hasActiveSchedule =

                scheduleRepository.existsByWorkOrderIdAndStatusIn(

                        workOrderId,

                        MaintenanceScheduleStatus.activeStatuses());


        if (hasActiveSchedule) {

            throw new BusinessException(ErrorCode.BOOKING_CONFLICT);
        }


        // 10. 주말 및 공휴일 확인
        BookingCalendarPolicy.ClosedDayReason closedDay =

                calendarPolicy.getClosedDayReason(date, now);


        // 주말인 경우
        if (closedDay

                == BookingCalendarPolicy.ClosedDayReason.WEEKEND) {

            return createResponse(

                    workOrderId,

                    technicianId,

                    date,

                    durationMinutes,

                    now,

                    List.of(),

                    "주말에는 방문 예약을 요청할 수 없습니다.");
        }


        // 공휴일인 경우
        if (closedDay

                == BookingCalendarPolicy.ClosedDayReason.HOLIDAY) {

            return createResponse(

                    workOrderId,

                    technicianId,

                    date,

                    durationMinutes,

                    now,

                    List.of(),

                    "공휴일에는 방문 예약을 요청할 수 없습니다.");
        }


        // 11. 해당 날짜 업무 시작 시각
        ZonedDateTime businessStart = date

                .atTime(bookingProperties.getBusinessStartTime())

                .atZone(bookingProperties.getTimeZone());


        // 12. 해당 날짜 업무 종료 시각
        ZonedDateTime businessEnd = date

                .atTime(bookingProperties.getBusinessEndTime())

                .atZone(bookingProperties.getTimeZone());


        // 13. 해당 날짜 기술자의 점유 예약 전체 조회
        List<MaintenanceSchedule> occupiedSchedules =

                scheduleRepository.findOccupiedSchedules(

                        technicianId,

                        MaintenanceScheduleStatus.occupyingStatuses(),

                        businessStart.toInstant(),

                        businessEnd.toInstant());


        // 14. 방문 시간 후보 목록
        List<AvailableSlotDTO> slots = new ArrayList<>();


        // 최소 준비시간 이후부터 예약 가능
        Instant earliestStart = now

                .plus(bookingProperties.minimumLeadDuration());


        // 최초 후보는 업무 시작 시각
        ZonedDateTime candidateStart = businessStart;


        // 15. 후보 생성 반복
        while (!candidateStart

                .plusMinutes(durationMinutes)

                .isAfter(businessEnd)) {


            ZonedDateTime candidateEnd = candidateStart

                    .plusMinutes(durationMinutes);


            Instant startAt = candidateStart.toInstant();

            Instant endAt = candidateEnd.toInstant();


            // 16. 최소 준비시간 확보 여부 확인
            boolean validLeadTime = startAt.isAfter(earliestStart);


            // 17. 기존 점유 예약과 시간 충돌 여부
            boolean overlapping = occupiedSchedules

                    .stream()

                    .anyMatch(schedule ->

                            startAt.isBefore(schedule.getEndAt())

                                    && endAt.isAfter(schedule.getStartAt()));


            // 18. 예약 가능한 후보 추가
            if (validLeadTime && !overlapping) {

                String slotId = createSlotId(

                        workOrderId,

                        technicianId,

                        startAt,

                        endAt);


                slots.add(new AvailableSlotDTO(

                        slotId,

                        startAt,

                        endAt));
            }


            // 19. 다음 후보 시간으로 이동
            candidateStart = candidateStart

                    .plusMinutes(bookingProperties.getSlotIntervalMinutes());
        }


        // 20. 예약 가능한 시간 후보가 없는 경우
        String unavailableReason = slots.isEmpty()

                ? "요청 가능한 방문 시간이 없습니다."

                : null;


        // 21. 최종 응답 반환
        return createResponse(

                workOrderId,

                technicianId,

                date,

                durationMinutes,

                now,

                slots,

                unavailableReason);
    }


    // =====================================
    // 방문 예약 요청 가능 작업지시인지 검증
    // =====================================

    private void validateWorkOrder(WorkOrder workOrder) {

        WorkOrderStatus status = workOrder.getStatus();


        if (status != WorkOrderStatus.ASSIGNED

                && status != WorkOrderStatus.IN_PROGRESS) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }


        Long technicianId = workOrder.getAssignedTo();


        if (technicianId == null || technicianId <= 0) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }


    // =====================================
    // 시간 후보 식별값 생성
    // =====================================

    private String createSlotId(

            Long workOrderId,

            Long technicianId,

            Instant startAt,

            Instant endAt

    ) {

        return workOrderId

                + ":"

                + technicianId

                + ":"

                + startAt

                + ":"

                + endAt;
    }


    // =====================================
    // 공통 예약 가능 시간 응답 생성
    // =====================================

    private AvailabilityResponseDTO createResponse(

            Long workOrderId,

            Long technicianId,

            LocalDate date,

            int durationMinutes,

            Instant now,

            List<AvailableSlotDTO> slots,

            String unavailableReason

    ) {

        return new AvailabilityResponseDTO(

                workOrderId,

                technicianId,

                date,

                bookingProperties.getTimeZone().getId(),

                durationMinutes,

                bookingProperties.getSlotIntervalMinutes(),

                now,

                List.copyOf(slots),

                unavailableReason);
    }
}