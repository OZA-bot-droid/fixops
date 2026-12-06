package com.fixops.workorder.booking.policy;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ReportBookingState;

import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;

import com.fixops.workorder.workorder.domain.BookingOwnerRole;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import org.springframework.stereotype.Component;

@Component
public class ReportBookingDisplayPolicy {

    public ReportBookingState resolve(Report report, WorkOrder workOrder, MaintenanceSchedule activeSchedule,
                                      MaintenanceSchedule latestSchedule) {

        // 1. 취소 또는 반려된 신고
        if (report.getStatus() == ReportStatus.CANCELLED || report.getStatus() == ReportStatus.REJECTED) {

            return ReportBookingState.BOOKING_UNAVAILABLE;
        }

        // 2. 완료된 신고
        if (report.getStatus() == ReportStatus.COMPLETED) {

            return ReportBookingState.WORK_COMPLETED;
        }

        // 3. 연결된 작업지시 없음
        if (workOrder == null) {

            return report.getWorkOrderId() == null ? ReportBookingState.WAITING_ASSIGNMENT : ReportBookingState.NOT_CONFIGURED;
        }

        // 4. 종료된 작업지시
        if (workOrder.getStatus() == WorkOrderStatus.CANCELLED || workOrder.getStatus() == WorkOrderStatus.REJECTED) {

            return ReportBookingState.BOOKING_UNAVAILABLE;
        }

        // 5. 완료된 작업지시
        if (workOrder.getStatus() == WorkOrderStatus.COMPLETED) {

            return ReportBookingState.WORK_COMPLETED;
        }

        // 6. 현재 활성 예약을 우선 확인
        if (activeSchedule != null) {

            if (activeSchedule.getStatus() == MaintenanceScheduleStatus.CONFIRMED) {

                return ReportBookingState.BOOKING_CONFIRMED;
            }

            if (activeSchedule.getStatus().isNegotiating()) {

                return ReportBookingState.NEGOTIATING;
            }
        }

        // 7. 기술자 배정 대기
        if (workOrder.getStatus() == WorkOrderStatus.REPORTED || workOrder.getAssignedTo() == null) {

            return ReportBookingState.WAITING_ASSIGNMENT;
        }

        // 8. 최근 방문 완료
        if (latestSchedule != null && latestSchedule.getStatus() == MaintenanceScheduleStatus.COMPLETED) {

            return ReportBookingState.VISIT_COMPLETED;
        }

        // 9. 예약 정책 설정 검증
        BookingOwnerRole owner = workOrder.getBookingOwnerRole();

        Integer duration = workOrder.getEstimatedDurationMinutes();

        if (owner == null || duration == null || duration < 30 || duration > 480 || duration % 30 != 0) {

            return ReportBookingState.NOT_CONFIGURED;
        }

        // 10. 기술자 예약 대기
        if (owner == BookingOwnerRole.TECHNICIAN) {

            return ReportBookingState.WAITING_TECHNICIAN_BOOKING;
        }

        // 11. 관리자 예약 대기
        if (owner == BookingOwnerRole.ADMIN) {

            return ReportBookingState.WAITING_ADMIN_BOOKING;
        }

        // 12. 이전 예약이 취소·거절·만료된 경우
        if (latestSchedule != null) {

            MaintenanceScheduleStatus latestStatus = latestSchedule.getStatus();

            if (latestStatus == MaintenanceScheduleStatus.CANCELLED || latestStatus == MaintenanceScheduleStatus.REJECTED || latestStatus == MaintenanceScheduleStatus.EXPIRED) {

                return ReportBookingState.REBOOKING_REQUIRED;
            }
        }

        // 13. 최초 예약 대기
        return ReportBookingState.WAITING_BOOKING;
    }
}