package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ScheduleProposal;
import com.fixops.workorder.booking.domain.ScheduleProposalStatus;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.workorder.domain.WorkOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import java.util.Objects;


@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class BookingLifecycleService {

    private final MaintenanceScheduleRepository scheduleRepository;

    private final BookingLockService bookingLockService;

    private final Clock clock;

    // 작업 시작 가능 여부 및 불가 사유
    public record WorkStartDecision(boolean allowed, String unavailableReason) {
    }

    // 기술자 재배정에 따른 활성 예약 자동 취소
    public void cancelForReassignment(WorkOrder workOrder, Long userId) {

        cancelActiveSchedule(workOrder, userId, "작업지시 담당 기술자 재배정으로 인한 자동 취소");
    }


    // 작업지시 취소에 따른 활성 예약 자동 취소
    public void cancelForWorkOrderCancellation(WorkOrder workOrder, Long userId) {

        cancelActiveSchedule(workOrder, userId, "작업지시 취소로 인한 자동 취소");
    }


    // 작업지시 상세 조회용 작업 시작 가능 여부 확인
    public WorkStartDecision getWorkStartDecision(WorkOrder workOrder) {

        MaintenanceSchedule activeSchedule = scheduleRepository.findByWorkOrderIdAndStatusIn(workOrder.getId(),
                                                                                             MaintenanceScheduleStatus.activeStatuses()).orElse(
                null);


        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);


        return evaluateWorkStart(workOrder, activeSchedule, now);
    }

    // 실제 작업 시작 전 방문 예약 검증
    public void validateScheduleForWorkStart(WorkOrder workOrder) {

        // 호출자가 WorkOrder 행을 먼저 잠근 상태여야 함
        MaintenanceSchedule activeSchedule = scheduleRepository.findActiveScheduleForUpdate(workOrder.getId(),
                                                                                            MaintenanceScheduleStatus.activeStatuses()).orElse(null);


        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);


        WorkStartDecision decision = evaluateWorkStart(workOrder, activeSchedule, now);


        if (!decision.allowed()) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }

    // 작업 시작 가능 여부 공통 판단
    private WorkStartDecision evaluateWorkStart(WorkOrder workOrder, MaintenanceSchedule activeSchedule,
                                                Instant now) {

        // 1. 작업 시작 가능 상태 검증
        if (workOrder.getStatus() != WorkOrderStatus.ASSIGNED) {

            return new WorkStartDecision(false, "배정 완료 상태의 작업만 시작할 수 있습니다.");
        }


        // 2. 담당 기술자 존재 여부
        if (workOrder.getAssignedTo() == null) {

            return new WorkStartDecision(false, "담당 기술자가 배정되지 않았습니다.");
        }


        // 3. 예약 주체 설정 여부
        if (workOrder.getBookingOwnerRole() == null) {

            return new WorkStartDecision(false, "예약 주체가 설정되지 않은 작업지시입니다.");
        }

        // 4. 관리자 직접 등록 및 개인 세대 신고 기반 작업은 예약 필수
        boolean bookingRequired = workOrder.getBookingOwnerRole().requiresBooking();

        // 5. 활성 예약이 없는 경우
        if (activeSchedule == null) {

            // 예약이 필수인 작업
            if (bookingRequired) {

                String reason = workOrder.getBookingOwnerRole() == BookingOwnerRole.ADMIN ? "관리자가 방문 예약을 확정한 후 작업을 시작할 수 있습니다." : "방문 예약이 확정된 후 작업을 시작할 수 있습니다.";

                return new WorkStartDecision(false, reason);
            }

            // 예약이 필수가 아닌 작업
            return new WorkStartDecision(true, null);
        }


        // 6. 예약 담당 기술자와 현재 담당 기술자 일치 여부
        if (!Objects.equals(activeSchedule.getTechnicianId(), workOrder.getAssignedTo())) {

            return new WorkStartDecision(false, "방문 예약의 담당 기술자가 현재 배정 정보와 일치하지 않습니다.");
        }


        // 7. 예약 확정 여부
        if (activeSchedule.getStatus() != MaintenanceScheduleStatus.CONFIRMED) {

            return new WorkStartDecision(false, "방문 예약이 아직 확정되지 않았습니다.");
        }


        // 8. 방문 시작 예정 시각 도달 여부
        if (now.isBefore(activeSchedule.getStartAt())) {

            return new WorkStartDecision(false, "방문 예정 시각 이후에 작업을 시작할 수 있습니다.");
        }


        // 9. 모든 작업 시작 조건 충족
        return new WorkStartDecision(true, null);
    }

//    // 작업지시 완료 전 활성 예약 존재 여부 검증
//    public void validateNoActiveScheduleForCompletion(WorkOrder workOrder) {
//
//        // 활성 예약이 존재하는지 조회
//        Optional<MaintenanceSchedule> activeSchedule = scheduleRepository.findActiveScheduleForUpdate(workOrder.getId(), MaintenanceScheduleStatus.activeStatuses());
//
//
//        // 협의 중이거나 확정된 예약이 존재하면
//        // 작업지시 완료 처리 불가
//        if (activeSchedule.isPresent()) {
//
//            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
//        }
//    }

    // 작업지시 완료에 따른 방문 예약 자동 완료
    public void completeScheduleForWorkCompletion(WorkOrder workOrder, Long userId) {

        // 1. 작업 진행 상태 검증
        if (workOrder.getStatus() != WorkOrderStatus.IN_PROGRESS) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }

        // 2. 담당 기술자 검증
        if (userId == null || !Objects.equals(workOrder.getAssignedTo(), userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 3. 활성 예약 잠금 조회
        // 호출자가 WorkOrder 행을 먼저 잠근 상태여야 함
        Optional<MaintenanceSchedule> activeSchedule = scheduleRepository.findActiveScheduleForUpdate(workOrder.getId(),
                                                                                                      MaintenanceScheduleStatus.activeStatuses());

        // 4. 활성 예약이 없는 작업은 기존대로 완료 처리
        // 예약이 필요 없는 작업 또는 이미 방문 완료된 작업
        if (activeSchedule.isEmpty()) {

            return;
        }

        MaintenanceSchedule schedule = activeSchedule.get();

        // 5. 확정 예약 여부 검증
        if (schedule.getStatus() != MaintenanceScheduleStatus.CONFIRMED) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }

        // 6. 예약 담당 기술자와 작업 담당 기술자 일치 여부
        if (!Objects.equals(schedule.getTechnicianId(), workOrder.getAssignedTo())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 7. 기존 일정 협의 방식의 Proposal 정합성 검증
        ScheduleProposal proposal = schedule.getCurrentProposalId() == null ? null : bookingLockService.lockCurrentProposal(
                schedule, schedule.getCurrentProposalId());

        if (proposal != null && proposal.getStatus() != ScheduleProposalStatus.ACCEPTED) {

            throw new IllegalStateException("확정 예약의 Proposal 상태가 올바르지 않습니다.");
        }

        // 8. 현재 기준 시각
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        // 9. 방문 예약 완료
        // 기존 도메인 메서드에서 기술자 및 예약 시각 재검증
        schedule.complete(userId, now);

        // 10. 변경사항 DB 반영
        scheduleRepository.flush();
    }


    // 활성 예약 자동 취소 공통 처리
    private void cancelActiveSchedule(WorkOrder workOrder, Long userId, String reason) {

        // 1. 활성 예약 잠금 조회
        // 호출자가 WorkOrder 행을 먼저 잠근 상태여야 함
        Optional<MaintenanceSchedule> activeSchedule = scheduleRepository.findActiveScheduleForUpdate(workOrder.getId(), MaintenanceScheduleStatus.activeStatuses());


        // 2. 활성 예약이 없으면 추가 처리 없이 종료
        if (activeSchedule.isEmpty()) {

            return;
        }


        MaintenanceSchedule schedule = activeSchedule.get();


        // 3. 현재 Proposal 잠금 조회
        ScheduleProposal proposal = schedule.getCurrentProposalId() == null ? null : bookingLockService.lockCurrentProposal(
                schedule, schedule.getCurrentProposalId());

        // 4. 현재 처리 기준 시각
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);


        // 5. 일정 협의 중인 예약 처리
        if (schedule.getStatus().isNegotiating()) {

            // 협의 중인 예약은 현재 Proposal이
            // 반드시 PENDING 상태여야 함
            if (proposal == null || !proposal.getStatus().isPending()) {

                throw new IllegalStateException("협의 중인 예약의 현재 Proposal 상태가 " + "올바르지 않습니다.");
            }


            // 현재 Proposal 취소
            proposal.cancel(userId, reason, now);

        } else {

            // 6. 확정 예약 상태 및 기존 Proposal 정합성 검증
            if (schedule.getStatus() != MaintenanceScheduleStatus.CONFIRMED || (proposal != null && proposal.getStatus() != ScheduleProposalStatus.ACCEPTED)) {

                throw new IllegalStateException("활성 예약 상태가 올바르지 않습니다.");
            }
        }


        // 7. MaintenanceSchedule 자동 취소
        schedule.cancel(userId, reason, now);


        // 8. 변경사항 DB 반영 및 제약조건 조기 검증
        scheduleRepository.flush();
    }
}