package com.fixops.workorder.booking.policy;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.ScheduleProposal;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;

import java.util.Set;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;

@Component
@RequiredArgsConstructor
public class BookingAccessPolicy {

    private final ReportRepository reportRepository;
    private final MemberAuthorizationService authorizationService;

    // 인증 사용자 ID 검증
    public void validateActor(Long userId) {

        if (userId == null || userId <= 0) {

            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
    }


    // 최초 예약 요청 권한 확인
    public void validateCreateSchedule(WorkOrder workOrder, Long userId) {

        validateActor(userId);


        // WorkOrder 생성 관리자 확인
        boolean creatorAdmin = Objects.equals(workOrder.getReportedBy(), userId);


        // 연결된 신고의 최초 신고자 확인
        boolean reportOwner = reportRepository.findByWorkOrderId(workOrder.getId()).map(
                report -> Objects.equals(report.getReportedBy(), userId)).orElse(false);


        // 현재 DB에서 확인 가능한 요청자만 허용
        if (!creatorAdmin && !reportOwner) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        // TODO:
        // Member 연동 이후 실제 USER / ADMIN 역할 검증
        // 조직 및 단지 접근 권한 검증
        // 입주민 세대 소속 검증
        // 관리자 관리 범위 검증
    }

    // 해당 예약의 일정 협의 참여자(예약의 최초 요청자와 배정된 기술자)인지 확인
    // 관리자라고 하더라도 자신이 시작하지 않은 예약을 임의로 수락하거나 시간 제안 못하게 막음
    public void validateNegotiationParticipant(MaintenanceSchedule schedule, Long userId) {

        validateActor(userId);


        boolean requester = Objects.equals(schedule.getRequestedBy(), userId);

        boolean technician = Objects.equals(schedule.getTechnicianId(), userId);


        if (!requester && !technician) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // 현재 Proposal에 응답할 권한 검증
    // 현재 순서에 실제로 응답해야 하는 사용자인지 확인
    public void validateProposalResponder(MaintenanceSchedule schedule, ScheduleProposal proposal, Long userId) {

        validateNegotiationParticipant(schedule, userId);


        Long expectedResponderId = switch (schedule.getStatus()) {

            case PENDING -> schedule.getTechnicianId();

            case COUNTER_PROPOSED -> schedule.getRequestedBy();

            default -> throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        };


        if (!Objects.equals(expectedResponderId, userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        // 자기 자신이 제안한 시간에는 응답 불가
        if (Objects.equals(proposal.getProposedBy(), userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // 예약 취소 권한 검증
    public void validateCancelSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        if (!canCancelSchedule(workOrder, schedule, userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // TODO: Member 연동 이후 실제 역할 및 접근 권한 검증
    }

    // 방문 완료 권한 검증
    public void validateCompleteSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        validateActor(userId);

        boolean scheduleTechnician = Objects.equals(schedule.getTechnicianId(), userId);

        boolean assignedTechnician = Objects.equals(workOrder.getAssignedTo(), userId);

        if (!scheduleTechnician || !assignedTechnician) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }


    // 해당 예약을 조회할 수 있는 사용자 관계 확인
    public boolean canViewSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        validateActor(userId);


        // 최초 예약 요청자
        boolean requester = Objects.equals(schedule.getRequestedBy(), userId);


        // 해당 예약에 기록된 기술자
        boolean technician = Objects.equals(schedule.getTechnicianId(), userId);


        // WorkOrder 생성자
        boolean creator = Objects.equals(workOrder.getReportedBy(), userId);


        // 연결된 신고의 실제 신고자
        return requester || technician || creator || isReportOwner(workOrder, userId);
    }


    // 예약 상세 및 협의 이력 조회 권한 검증
    public void validateViewSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        if (!canViewSchedule(workOrder, schedule, userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // 특정 WorkOrder의 전체 예약 이력 조회 권한
    public void validateViewWorkOrderSchedules(WorkOrder workOrder, Long userId) {

        validateActor(userId);


        // 작업지시 생성 관리자
        boolean creatorAdmin = Objects.equals(workOrder.getReportedBy(), userId);


        // 현재 작업지시 담당 기술자
        boolean assignedTechnician = Objects.equals(workOrder.getAssignedTo(), userId);


        if (!creatorAdmin && !assignedTechnician) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // 예약 취소 버튼 표시용 사용자 관계 확인
    public boolean canCancelSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        validateActor(userId);


        boolean requester = Objects.equals(schedule.getRequestedBy(), userId);


        boolean technician = Objects.equals(schedule.getTechnicianId(), userId) && Objects.equals(
                workOrder.getAssignedTo(), userId);


        boolean creatorAdmin = Objects.equals(workOrder.getReportedBy(), userId);


        return requester || technician || creatorAdmin;
    }

    // 조회용 방문 완료 권한
    // 방문 완료 버튼 표시용 사용자 관계 확인
    public boolean canCompleteSchedule(WorkOrder workOrder, MaintenanceSchedule schedule, Long userId) {

        validateActor(userId);


        boolean scheduleTechnician = Objects.equals(schedule.getTechnicianId(), userId);


        boolean assignedTechnician = Objects.equals(workOrder.getAssignedTo(), userId);


        return scheduleTechnician && assignedTechnician;
    }

    // 예약에 연결된 WorkOrder 범위 인증 및 인가
    public AuthorizationDecision requireScope(String bearer, WorkOrder workOrder, Set<MemberRole> roles) {

        return authorizationService.require(bearer, workOrder.getOrganizationId(), workOrder.getComplexId(),
                                            workOrder.getLocationId(), roles);
    }


    // 최초 예약 생성 및 가용 시간 조회 권한
    public Long requireCreateSchedule(String bearer, WorkOrder workOrder) {
        return requireCreateScheduleDecision(bearer, workOrder).memberId();
    }

    public AuthorizationDecision requireCreateScheduleDecision(String bearer, WorkOrder workOrder) {

        // 1. 실제 조직 역할 및 접근 권한 검증
        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), "BOOKING_WRITE",
                Set.of(MemberRole.ADMIN, MemberRole.USER, MemberRole.TECHNICIAN));


        Long userId = decision.memberId();

        validateActor(userId);


        // 2. 해당 작업지시의 예약 주체 확인
        BookingOwnerRole ownerRole = workOrder.getBookingOwnerRole();


        // 기존 작업지시 중 예약 주체가 미설정된 경우
        if (ownerRole == null) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }


        // 3. 예약 주체별 권한 검증
        switch (ownerRole) {

            // 관리자 직접 생성 작업
            case ADMIN -> {

                if (decision.role() != MemberRole.ADMIN || !Objects.equals(workOrder.getReportedBy(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }


            // 개인 세대 신고
            case USER -> {

                if (decision.role() != MemberRole.USER) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }


                // 최초 신고자 본인 및 세대 예약 범위 검증
                requireHouseholdBookingTarget(workOrder, decision);
                requireReportOwner(workOrder, decision);
            }


            // 공용시설 및 공장 신고
            case TECHNICIAN -> {

                if (decision.role() != MemberRole.TECHNICIAN || !Objects.equals(workOrder.getAssignedTo(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }
        }


        return decision;
    }


    // 예약 상세 및 협의 이력 조회 권한
    public Long requireViewSchedule(String bearer, WorkOrder workOrder, MaintenanceSchedule schedule) {

        // 1. Member 인증 및 조직·단지·장소 권한 검증
        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), "BOOKING_READ",
                Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN, MemberRole.USER));


        Long userId = decision.memberId();

        validateActor(userId);


        // 2. 역할별 조회 권한 검증
        switch (decision.role()) {

            // 관리자는 관리 범위의 전체 예약 조회
            case ADMIN -> {
                return userId;
            }

            // 기술자는 자신에게 배정되었던 예약 조회
            case TECHNICIAN -> {

                if (!Objects.equals(schedule.getTechnicianId(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }

            // 일반 사용자는 본인 신고에 연결된 예약 조회
            case USER -> {

                requireReportOwner(workOrder, decision);
            }
        }

        return userId;
    }


    // 예약 협의 참여 권한
    public Long requireNegotiationParticipant(String bearer, WorkOrder workOrder, MaintenanceSchedule schedule,
                                              String operation) {

        if (!"BOOKING_WRITE".equals(operation) && !"BOOKING_APPROVE".equals(operation)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), operation,
                Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN, MemberRole.USER));


        Long userId = decision.memberId();


        validateScheduleRole(decision, workOrder, schedule);


        validateNegotiationParticipant(schedule, userId);


        if (decision.role() == MemberRole.TECHNICIAN && !Objects.equals(workOrder.getAssignedTo(), userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        return userId;
    }


    // 예약 취소 권한
    public Long requireCancelSchedule(String bearer, WorkOrder workOrder, MaintenanceSchedule schedule) {

        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), "BOOKING_WRITE",
                Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN, MemberRole.USER));


        Long userId = decision.memberId();


        validateScheduleRole(decision, workOrder, schedule);


        if (decision.role() == MemberRole.TECHNICIAN && !Objects.equals(workOrder.getAssignedTo(), userId)) {
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
        validateCancelSchedule(workOrder, schedule, userId);


        return userId;
    }


    // 방문 완료 권한
    public Long requireCompleteSchedule(String bearer, WorkOrder workOrder, MaintenanceSchedule schedule) {

        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), "BOOKING_APPROVE", Set.of(MemberRole.TECHNICIAN));


        Long userId = decision.memberId();


        validateCompleteSchedule(workOrder, schedule, userId);


        return userId;
    }


    // 작업지시의 전체 예약 이력 조회 권한
    public Long requireWorkOrderSchedules(String bearer, WorkOrder workOrder) {

        // 1. ADMIN 및 TECHNICIAN 조직·단지 접근 권한 검증
        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, workOrder.getOrganizationId(),
                workOrder.getComplexId(), workOrder.getLocationId(), "BOOKING_STAFF_READ",
                Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN));

        Long userId = decision.memberId();

        // 2. 관리자는 관리 범위 내 전체 예약 이력 조회 허용
        if (decision.role() == MemberRole.ADMIN) {

            return userId;
        }

        // 3. 기술자는 현재 자신에게 배정된 WorkOrder만 조회
        if (decision.role() != MemberRole.TECHNICIAN || !Objects.equals(workOrder.getAssignedTo(), userId)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 4. 기존 기술자 관계 검증 유지
        validateViewWorkOrderSchedules(workOrder, userId);

        return userId;
    }

    // 실제 조직 역할과 예약 관계 검증
    private void validateScheduleRole(AuthorizationDecision decision, WorkOrder workOrder,
                                      MaintenanceSchedule schedule) {

        Long userId = decision.memberId();


        switch (decision.role()) {

            case ADMIN -> {

                if (!Objects.equals(workOrder.getReportedBy(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }

            case TECHNICIAN -> {

                if (!Objects.equals(schedule.getTechnicianId(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }

            case USER -> {

                requireHouseholdBookingTarget(workOrder, decision);
                if (!Objects.equals(schedule.getRequestedBy(), userId)) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }

                requireReportOwner(workOrder, decision);
            }
        }
    }


    private void requireHouseholdBookingTarget(WorkOrder order, AuthorizationDecision decision) {
        if ("HOUSEHOLD".equals(decision.accountType()) &&
                (order.getBookingOwnerRole() != BookingOwnerRole.USER ||
                 !Objects.equals(order.getLocationId(), decision.homeLocationId()))) {
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // 연결된 신고의 실제 소유자 여부
    private boolean isReportOwner(WorkOrder workOrder, Long userId) {

        return reportRepository.findByWorkOrderId(workOrder.getId()).map(report -> Objects.equals(report.getReportedBy(), userId)
                && Objects.equals(report.getOrganizationId(), workOrder.getOrganizationId())
                && Objects.equals(report.getComplexId(), workOrder.getComplexId())
                && Objects.equals(report.getLocationId(), workOrder.getLocationId())).orElse(false);
    }


    // 연결된 신고의 실제 소유권 검증
    private void requireReportOwner(WorkOrder workOrder, AuthorizationDecision decision) {

        boolean owns = reportRepository.findByWorkOrderId(workOrder.getId()).map(report ->
            Objects.equals(report.getReportedBy(), decision.memberId())
            && decision.ownsOccupancy(report.getReporterOccupancyVersion())
            && Objects.equals(report.getReporterHomeLocationId(), decision.homeLocationId())
            && Objects.equals(report.getOrganizationId(), workOrder.getOrganizationId())
            && Objects.equals(report.getComplexId(), workOrder.getComplexId())
            && Objects.equals(report.getLocationId(), workOrder.getLocationId())).orElse(false);
        if (!owns) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }
}