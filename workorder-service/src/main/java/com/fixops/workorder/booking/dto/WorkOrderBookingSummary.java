package com.fixops.workorder.booking.dto;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import java.time.Instant;

public record WorkOrderBookingSummary(

        State state,

        Boolean required,

        MaintenanceScheduleStatus scheduleStatus,

        Instant startAt,

        Instant endAt

) {

    public static WorkOrderBookingSummary resolve(WorkOrder order, MaintenanceSchedule schedule) {

        Boolean required = order.getBookingOwnerRole() == null ? null : order.getBookingOwnerRole().requiresBooking();

        // 활성 예약 또는 최신 예약이 있는 경우
        if (schedule != null) {

            return new WorkOrderBookingSummary(State.valueOf(schedule.getStatus().name()), required,
                    schedule.getStatus(), schedule.getStartAt(), schedule.getEndAt());
        }

        State state;

        // 종료된 작업지시
        if (order.getStatus() == WorkOrderStatus.COMPLETED || order.getStatus() == WorkOrderStatus.REJECTED || order.getStatus() == WorkOrderStatus.CANCELLED) {

            state = State.NOT_APPLICABLE;
        } else if (order.getAssignedTo() == null) {

            state = State.WAITING_ASSIGNMENT;
        } else if (required == null) {

            state = State.NOT_CONFIGURED;
        } else {

            state = required ? State.WAITING_BOOKING : State.BOOKING_OPTIONAL;
        }

        return new WorkOrderBookingSummary(state, required, null, null, null);
    }

    public enum State {

        WAITING_ASSIGNMENT,

        WAITING_BOOKING,

        BOOKING_OPTIONAL,

        NOT_CONFIGURED,

        NOT_APPLICABLE,

        PENDING,

        COUNTER_PROPOSED,

        CONFIRMED,

        CANCELLED,

        REJECTED,

        EXPIRED,

        COMPLETED
    }
}