package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ScheduleProposal;
import com.fixops.workorder.booking.dto.*;
import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.booking.repository.ScheduleProposalRepository;
import com.fixops.workorder.booking.repository.ScheduleSpecifications;
import com.fixops.workorder.booking.domain.ReportBookingState;
import com.fixops.workorder.booking.policy.ReportBookingDisplayPolicy;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.repository.ReportRepository;

import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;

import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;
import com.fixops.workorder.common.security.client.ScopedMemberNames;
import com.fixops.workorder.common.security.client.ScopedMemberNames.Scope;

import lombok.extern.slf4j.Slf4j;

import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.policy.ReportAuthorization;
import org.springframework.data.jpa.domain.Specification;
import com.fixops.workorder.booking.config.BookingProperties;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
// REPEATABLE_READ를 사용하면 하나의 조회 트랜잭션에서 동일한 스냅샷을 기준으로 데이터를 조회
public class ScheduleQueryService {

    private final MaintenanceScheduleRepository scheduleRepository;

    private final ScheduleProposalRepository proposalRepository;

    private final WorkOrderRepository workOrderRepository;

    private final ReportRepository reportRepository;

    private final BookingAccessPolicy accessPolicy;

    private final Clock clock;

    private final MemberAuthorizationService authorizationService;

    private final ReportAuthorization reportAuthorization;

    private final BookingProperties bookingProperties;

    private final ReportBookingDisplayPolicy reportBookingDisplayPolicy;

    private final MemberAuthorizationClient memberAuthorizationClient;

    // gRPC 예약 이력 최대 조회 건수
    private static final int MAX_GRPC_HISTORY_SIZE = 100;

    // 관리자 예약 목록
    public Page<ScheduleReadDTO> getSchedules(ScheduleSearchDTO dto, String bearer) {

        Pageable pageable = validateSearch(dto);

        // 1. ADMIN 역할 및 조직·단지 권한 검증
        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, dto.getOrganizationId(),
                dto.getComplexId(), dto.getLocationId(), "BOOKING_ADMIN_READ", Set.of(MemberRole.ADMIN));

        Long userId = decision.memberId();

        // 2. 관리 권한이 있는 조직·단지의 전체 예약 조회
        Page<MaintenanceSchedule> schedules = scheduleRepository.findAll(
                ScheduleSpecifications.search(dto, null, dto.getTechnicianId(), null), pageable);

        // 3. 조회 응답 DTO 변환
        return mapPage(schedules, userId, bearer);
    }


    // 기술자 본인의 예약 목록
    public Page<ScheduleReadDTO> getMySchedules(ScheduleSearchDTO dto, String bearer) {

        Pageable pageable = validateSearch(dto);


        // 다른 기술자 ID를 전달하는 방식 차단
        if (dto.getTechnicianId() != null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // TECHNICIAN 역할 및 조직·단지 권한 검증
        AuthorizationDecision decision = authorizationService.requireTechnician(bearer, dto.getOrganizationId(),
                                                                                dto.getComplexId());

        Long userId = decision.memberId();

        Page<MaintenanceSchedule> schedules = scheduleRepository.findAll(
                ScheduleSpecifications.search(dto, null, userId, null), pageable);


        return mapPage(schedules, userId, bearer);
    }


    // 요청자 본인의 예약 목록
    public Page<ScheduleReadDTO> getRequestedSchedules(ScheduleSearchDTO dto, String bearer) {

        Pageable pageable = validateSearch(dto);

        // 요청자용 목록에서는 기술자 ID 검색 미지원
        if (dto.getTechnicianId() != null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // ADMIN 및 USER 역할과 조직·단지·세대 권한 검증
        AuthorizationDecision decision = authorizationService.requireBookingOperation(bearer, dto.getOrganizationId(),
                dto.getComplexId(), dto.getLocationId(), "BOOKING_REQUESTED_READ",
                Set.of(MemberRole.ADMIN, MemberRole.USER));

        Long userId = decision.memberId();

        Specification<MaintenanceSchedule> specification = ScheduleSpecifications.search(dto,
                                                                                         decision.role() == MemberRole.ADMIN ? userId : null,
                                                                                         null, userId);

        if (decision.role() == MemberRole.USER) {

            specification = specification.and(ScheduleSpecifications.reportOwner(userId, decision.occupancyVersion(), decision.homeLocationId()));
        }

        Page<MaintenanceSchedule> schedules = scheduleRepository.findAll(specification, pageable);

        return mapPage(schedules, userId, bearer);
    }


    // 기존 REST 예약 상세 조회
    public ScheduleReadDTO getSchedule(Long scheduleId, String bearer) {

        return querySchedule(scheduleId, bearer, null, null, false);
    }

    // gRPC 인증 범위 기반 예약 상세 조회
    public ScheduleReadDTO getScheduleForScope(Long scheduleId, String bearer, Long organizationId, Long complexId) {

        // 1. 필수 ID 검증
        validateRequiredId(scheduleId);

        validateRequiredId(organizationId);

        // 2. 선택적 단지 ID 검증
        if (complexId != null) {

            validateRequiredId(complexId);
        }

        // 3. 공통 예약 상세 조회
        return querySchedule(scheduleId, bearer, organizationId, complexId, true);
    }

    // 공통 방문 예약 상세 조회
    private ScheduleReadDTO querySchedule(Long scheduleId, String bearer, Long organizationId, Long complexId,
                                          boolean enforceScope) {

        // 1. 예약 조회
        MaintenanceSchedule schedule = findSchedule(scheduleId);

        // 2. 연결된 작업지시 조회
        WorkOrder workOrder = findWorkOrder(schedule.getWorkOrderId());

        // 3. gRPC 조직 및 단지 범위 검증
        if (enforceScope) {

            if (!Objects.equals(organizationId, workOrder.getOrganizationId()) || !Objects.equals(complexId, workOrder.getComplexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
        }

        // 4. 기존 예약 조회 권한 검증
        Long userId = accessPolicy.requireViewSchedule(bearer, workOrder, schedule);

        // 5. 현재 일정 협의 정보 조회
        ScheduleProposal proposal = findCurrentProposal(schedule);

        // 6. 동일한 기준 시각 사용
        Instant now = clock.instant();

        // 7. 이전 미완료 예약 조회
        Map<Long, Instant> overdueEndTimes = loadOverdueEndTimes(List.of(schedule), now);

        // 8. 담당 기술자 및 예약 요청자 이름 조회
        Map<Long, String> memberNames = resolveScheduleMemberNames(bearer, workOrder, schedule);

        // 9. 회원 이름을 포함한 DTO 반환
        return toReadDTO(schedule, workOrder, proposal, userId, now, overdueEndTimes, memberNames);
    }


    // 전체 일정 협의 이력 조회
    public List<ScheduleProposalResponseDTO> getProposals(Long scheduleId, String bearer) {

        MaintenanceSchedule schedule = findSchedule(scheduleId);

        WorkOrder workOrder = findWorkOrder(schedule.getWorkOrderId());

        accessPolicy.requireViewSchedule(bearer, workOrder, schedule);

        return proposalRepository.findByScheduleIdOrderByCreatedAtAscIdAsc(scheduleId).stream().map(
                ScheduleProposalResponseDTO::fromEntity).toList();
    }

    // 기존 REST 작업지시별 예약 이력 조회
    public List<ScheduleReadDTO> getWorkOrderSchedules(Long workOrderId, String bearer) {

        return queryWorkOrderSchedules(workOrderId, bearer, null, null, false, null);
    }


    // gRPC 작업지시별 예약 이력 조회
    public List<ScheduleReadDTO> getWorkOrderSchedulesForScope(Long workOrderId, String bearer, Long organizationId,
                                                               Long complexId, int limit) {

        // 1. 필수 ID 검증
        validateRequiredId(workOrderId);
        validateRequiredId(organizationId);

        // 2. 선택적 단지 ID 검증
        validateOptionalId(complexId);

        // 3. 조회 건수 검증
        if (limit < 1 || limit > MAX_GRPC_HISTORY_SIZE) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 4. 공통 조회
        return queryWorkOrderSchedules(workOrderId, bearer, organizationId, complexId, true, limit);
    }


    // 공통 작업지시별 예약 이력 조회
    private List<ScheduleReadDTO> queryWorkOrderSchedules(Long workOrderId, String bearer, Long organizationId,
                                                          Long complexId, boolean enforceScope, Integer limit) {

        // 1. 작업지시 조회
        WorkOrder workOrder = findWorkOrder(workOrderId);

        // 2. gRPC 조직 및 단지 범위 검증
        if (enforceScope) {

            if (!Objects.equals(organizationId, workOrder.getOrganizationId()) || !Objects.equals(complexId,
                                                                                                  workOrder.getComplexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
        }

        // 3. 기존 작업지시별 예약 이력 조회 권한 검증
        Long userId = accessPolicy.requireWorkOrderSchedules(bearer, workOrder);

        // 4. 방문 예약 이력 조회
        List<MaintenanceSchedule> schedules;

        if (limit == null) {

            // 기존 REST 전체 조회 유지
            schedules = scheduleRepository.findByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId);

        } else {

            // gRPC 최대 조회 건수 + 1건 조회
            // 추가 1건은 truncated 판단에 사용
            schedules = scheduleRepository.findByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId, PageRequest.of(0,
                                                                                                                   limit + 1)).getContent();
        }

        // 5. 현재 Proposal 일괄 조회
        Map<Long, ScheduleProposal> proposals = loadProposals(schedules);

        // 6. 동일한 기준 시각 사용
        Instant now = clock.instant();

        // 7. 이전 미완료 예약 일괄 조회
        Map<Long, Instant> overdueEndTimes = loadOverdueEndTimes(schedules, now);

        // 8. 예약 당시 담당자와 요청자의 이름을 기존 권한으로 조회
        ScopedMemberNames names = new ScopedMemberNames();
        Scope scope = bookingScope(workOrder);
        for (MaintenanceSchedule schedule : schedules) {
            names.add(scope, schedule.getTechnicianId(), schedule.getRequestedBy());
        }
        names.resolve(memberAuthorizationClient, bearer, MemberNameContext.BOOKING);
        return schedules.stream().map(
                schedule -> toReadDTO(schedule, workOrder, getCurrentProposal(schedule, proposals), userId, now,
                        overdueEndTimes, scheduleNames(names, scope, schedule))).toList();
    }


    // 내 신고 상세의 방문 예약 정보 조회
    // REST 신고 기반 방문 예약 정보 조회
    public ReportBookingContextDTO getReportBookingContext(Long reportId, String bearer) {

        return queryReportBookingContext(reportId, bearer, null, null, false);
    }


    // gRPC 신고 기반 방문 예약 정보 조회
    public ReportBookingContextDTO getReportBookingContextForScope(Long reportId, String bearer, Long organizationId,
                                                                   Long complexId) {

        // gRPC 인증 범위 검증
        if (organizationId == null || organizationId <= 0 || (complexId != null && complexId <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        return queryReportBookingContext(reportId, bearer, organizationId, complexId, true);
    }

    // 공통 신고 기반 방문 예약 정보 조회
    private ReportBookingContextDTO queryReportBookingContext(Long reportId, String bearer, Long organizationId,
                                                              Long complexId, boolean scoped) {

        validateRequiredId(reportId);

        // 1. 신고 조회
        Report report = reportRepository.findById(reportId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 2. 신고 소유권 및 일반 사용자 역할 검증
        AuthorizationDecision decision = reportAuthorization.requireOwner(bearer, report);

        if (decision.role() != MemberRole.USER) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        // 3. gRPC 조직 및 단지 범위 검증
        if (scoped && (!Objects.equals(organizationId, report.getOrganizationId()) || !Objects.equals(complexId,
                                                                                                      report.getComplexId()))) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 3. 연결된 작업지시가 없는 경우
        if (report.getWorkOrderId() == null) {

            ReportBookingState bookingState = reportBookingDisplayPolicy.resolve(report, null, null, null);


            return new ReportBookingContextDTO(
                    report.getId(),
                    report.getStatus(),
                    null,   // workOrderId
                    null,   // workOrderTitle
                    null,   // workOrderStatus
                    null,   // technicianId
                    null,   // technicianName (추가)
                    null,   // estimatedDurationMinutes
                    null,   // bookingOwnerRole
                    false,  // hasActiveSchedule
                    null,   // activeScheduleId
                    false,  // canRequestBooking
                    bookingState == ReportBookingState.WAITING_ASSIGNMENT ? "담당 기술자 배정을 기다리고 있습니다." : "현재 방문 예약을 할 수 없습니다.",
                    bookingState,
                    null,   // displayScheduleId
                    null,   // displayScheduleStatus
                    null,   // displayScheduleStartAt
                    null,   // displayScheduleEndAt
                    0L      // scheduleHistoryCount
            );
        }

        // 4. 연결된 작업지시 및 업무 범위 검증
        WorkOrder workOrder = findScopedReportWorkOrder(report);

        BookingOwnerRole bookingOwnerRole = workOrder.getBookingOwnerRole();

        // 5. 현재 활성 예약 조회
        MaintenanceSchedule activeSchedule = scheduleRepository.findByWorkOrderIdAndStatusIn(workOrder.getId(),
                MaintenanceScheduleStatus.activeStatuses()).orElse(null);

        boolean hasActiveSchedule = activeSchedule != null;

        // 6. 가장 최근 예약 조회
        MaintenanceSchedule latestSchedule = scheduleRepository.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(
                workOrder.getId()).orElse(null);

        // 7. 전체 예약 이력 건수
        long historyCount = scheduleRepository.countByWorkOrderId(workOrder.getId());

        // 8. 화면 표시 상태 판단
        ReportBookingState bookingState = reportBookingDisplayPolicy.resolve(report, workOrder, activeSchedule,
                latestSchedule);

        // 9. 화면에 표시할 예약 결정
        // 활성 예약 우선, 없으면 최근 예약
        MaintenanceSchedule displaySchedule = hasActiveSchedule ? activeSchedule : latestSchedule;

        // 10. 신규 예약 가능 여부 판단
        String unavailableReason = null;

        Integer duration = workOrder.getEstimatedDurationMinutes();

        if (bookingState == ReportBookingState.BOOKING_UNAVAILABLE || bookingState == ReportBookingState.WORK_COMPLETED) {

            unavailableReason = "종료된 작업은 신규 방문 예약을 할 수 없습니다.";
        } else if (hasActiveSchedule) {

            unavailableReason = "이미 등록된 방문 예약이 존재합니다.";
        } else if (!isBookableWorkOrder(workOrder)) {

            unavailableReason = "현재 작업 상태에서는 방문 예약을 할 수 없습니다.";
        } else if (workOrder.getAssignedTo() == null) {

            unavailableReason = "담당 기술자 배정을 기다리고 있습니다.";
        } else if (bookingOwnerRole == null) {

            unavailableReason = "예약 주체가 설정되지 않았습니다.";
        } else if (duration == null || duration < 30 || duration > 480 || duration % 30 != 0) {

            unavailableReason = "예상 방문 소요시간이 올바르게 설정되지 않았습니다.";
        } else if (bookingOwnerRole == BookingOwnerRole.TECHNICIAN) {

            unavailableReason = "담당 기술자가 방문 일정을 등록합니다.";
        } else if (bookingOwnerRole == BookingOwnerRole.ADMIN) {

            unavailableReason = "관리자가 방문 일정을 등록합니다.";
        }

        boolean canRequestBooking = unavailableReason == null;


        // 11. 담당 기술자 이름 조회
        String technicianName = resolveReportTechnicianName(bearer, report, workOrder);

        // 12. 최종 DTO 반환
        return new ReportBookingContextDTO(
                report.getId(),
                report.getStatus(),
                workOrder.getId(),
                workOrder.getTitle(),
                workOrder.getStatus(),
                workOrder.getAssignedTo(),
                technicianName,  // 추가
                duration,
                bookingOwnerRole,
                hasActiveSchedule,
                hasActiveSchedule ? activeSchedule.getId() : null,
                canRequestBooking,
                unavailableReason,
                bookingState,
                displaySchedule != null ? displaySchedule.getId() : null,
                displaySchedule != null ? displaySchedule.getStatus() : null,
                displaySchedule != null ? displaySchedule.getStartAt() : null,
                displaySchedule != null ? displaySchedule.getEndAt() : null,
                historyCount);
    }


    // 본인 신고의 담당 기술자 이름 조회
    private String resolveReportTechnicianName(String bearer, Report report, WorkOrder workOrder) {

        // 1. 담당 기술자가 배정되지 않은 경우
        Long technicianId = workOrder.getAssignedTo();

        if (technicianId == null) {

            return null;
        }


        try {

            // 2. Member Service에서 담당 기술자 이름 조회
            return memberAuthorizationClient.getMemberName(bearer, report.getOrganizationId(), report.getComplexId(),
                                                           report.getLocationId(), MemberNameContext.REPORT_OWNER,
                                                           technicianId);

        } catch (BusinessException ex) {

            // 3. 이름 조회 서비스 장애 시 기존 예약 정보 유지
            if (ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE) {

                log.warn("담당 기술자 이름 조회 실패. reportId={}, workOrderId={}", report.getId(), workOrder.getId());

                return null;
            }

            // 4. 인증·인가 및 입력값 오류는 기존 방식으로 처리
            throw ex;
        }
    }

    // 예약 상세 표시용 관련 회원 이름 조회
    private Map<Long, String> resolveScheduleMemberNames(String bearer, WorkOrder workOrder,
                                                         MaintenanceSchedule schedule) {

        try {

            // 담당 기술자 및 예약 요청자 이름 일괄 조회
            return memberAuthorizationClient.getMemberNames(
                    bearer,
                    workOrder.getOrganizationId(),
                    workOrder.getComplexId(),
                    workOrder.getLocationId(),
                    MemberNameContext.BOOKING,
                    schedule.getTechnicianId(),
                    schedule.getRequestedBy());

        } catch (BusinessException ex) {

            // 이름 조회 서비스 장애 시 기존 예약 상세 유지
            if (ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE) {

                log.warn("예약 관련 회원 이름 조회 실패. scheduleId={}, workOrderId={}", schedule.getId(), workOrder.getId());

                return Map.of();
            }


            // 인증·인가 및 입력값 오류는 기존 방식으로 처리
            throw ex;
        }
    }

    // 신고와 연결된 작업지시의 업무 범위 검증
    private WorkOrder findScopedReportWorkOrder(Report report) {

        WorkOrder workOrder = findWorkOrder(report.getWorkOrderId());

        if (!Objects.equals(report.getOrganizationId(), workOrder.getOrganizationId()) || !Objects.equals(
                report.getComplexId(), workOrder.getComplexId()) || !Objects.equals(report.getLocationId(),
                workOrder.getLocationId())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        return workOrder;
    }

    // 일반 사용자 본인 신고의 전체 예약 이력 조회
    // 기존 REST 신고별 예약 이력 조회
    public Page<ReportBookingHistoryDTO> getReportBookingHistory(Long reportId, String bearer, int page, int size) {

        return queryReportBookingHistory(reportId, bearer, page, size, null, null, false);
    }

    // gRPC 신고별 예약 이력 조회
    public Page<ReportBookingHistoryDTO> getReportBookingHistoryForScope(Long reportId, String bearer,
                                                                         Long organizationId, Long complexId, int page,
                                                                         int size) {

        // 1. 필수 ID 검증
        validateRequiredId(reportId);
        validateRequiredId(organizationId);

        // 2. 선택적 단지 ID 검증
        validateOptionalId(complexId);

        // 3. 공통 예약 이력 조회
        return queryReportBookingHistory(reportId, bearer, page, size, organizationId, complexId, true);
    }


    // 공통 신고별 예약 이력 조회
    private Page<ReportBookingHistoryDTO> queryReportBookingHistory(Long reportId, String bearer, int page, int size,
                                                                    Long organizationId, Long complexId,
                                                                    boolean enforceScope) {

        // 1. 신고 ID 검증
        validateRequiredId(reportId);

        // 2. 페이지 범위 검증
        if (page < 0 || size < 1 || size > 100) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. 실제 신고 조회
        Report report = reportRepository.findById(reportId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        // 4. 기존 신고 소유권 및 역할 검증
        AuthorizationDecision decision = reportAuthorization.requireOwner(bearer, report);

        if (decision.role() != MemberRole.USER) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 5. gRPC 조직 및 단지 범위 검증
        if (enforceScope) {

            if (!Objects.equals(organizationId, report.getOrganizationId()) || !Objects.equals(complexId,
                                                                                               report.getComplexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
        }

        // 6. 페이지 설정
        Pageable pageable = PageRequest.of(page, size);

        // 7. 연결된 작업지시가 없는 경우
        if (report.getWorkOrderId() == null) {

            return Page.empty(pageable);
        }

        // 8. 연결된 작업지시 업무 범위 검증
        WorkOrder workOrder = findScopedReportWorkOrder(report);

        // 9. 해당 작업지시의 예약 이력 페이지 조회
        return scheduleRepository.findByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrder.getId(), pageable).map(
                ReportBookingHistoryDTO::fromEntity);
    }


    // 8. 검색 조건 및 페이지네이션 검증
    private Pageable validateSearch(ScheduleSearchDTO dto) {

        if (dto == null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 필수 조직 ID
        validateRequiredId(dto.getOrganizationId());


        // 선택적 검색 ID
        validateOptionalId(dto.getComplexId());
        validateOptionalId(dto.getLocationId());
        validateOptionalId(dto.getAssetId());
        validateOptionalId(dto.getTechnicianId());


        // 페이지 범위 검증
        if (dto.getPage() < 0 || dto.getSize() < 1 || dto.getSize() > 100) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 시작 시각과 종료 시각이 모두 존재하는 경우
        // 반드시 시작 < 종료 조건 만족
        if (dto.getFromAt() != null && dto.getToAt() != null && !dto.getFromAt().isBefore(dto.getToAt())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 정렬 규칙 검증
        Sort sort = parseSort(dto.getSort());

        return PageRequest.of(dto.getPage(), dto.getSize(), sort);
    }


    // 허용 정렬 필드
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("startAt", "createdAt", "updatedAt");


    // 정렬 문자열 검증 및 변환
    private Sort parseSort(String sortValue) {

        if (sortValue == null || sortValue.isBlank()) {

            return Sort.by(Sort.Direction.ASC, "startAt", "id");
        }


        String[] parts = sortValue.trim().split(",", -1);


        if (parts.length != 2) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        String field = parts[0].trim();

        String directionValue = parts[1].trim().toLowerCase(Locale.ROOT);


        // 허용된 필드만 정렬 가능
        if (!ALLOWED_SORT_FIELDS.contains(field)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        Sort.Direction direction;

        switch (directionValue) {

            case "asc" -> direction = Sort.Direction.ASC;

            case "desc" -> direction = Sort.Direction.DESC;

            default -> throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 동일 시각 데이터의 정렬 순서를 일정하게 유지
        return Sort.by(direction, field, "id");
    }


    // 필수 ID 검증
    private void validateRequiredId(Long id) {

        if (id == null || id <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }


    // 선택적 ID 검증
    private void validateOptionalId(Long id) {

        if (id != null && id <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 예약 페이지의 DTO 일괄 변환
    private Page<ScheduleReadDTO> mapPage(Page<MaintenanceSchedule> schedules, Long userId, String bearer) {

        List<MaintenanceSchedule> content = schedules.getContent();

        // WorkOrder 일괄 조회
        Map<Long, WorkOrder> workOrders = loadWorkOrders(content);

        // 현재 Proposal 일괄 조회
        Map<Long, ScheduleProposal> proposals = loadProposals(content);

        // 동일한 기준 시각 사용
        Instant now = clock.instant();

        // 기술자별 이전 미완료 예약 일괄 조회
        Map<Long, Instant> overdueEndTimes = loadOverdueEndTimes(content, now);

        ScopedMemberNames names = new ScopedMemberNames();
        for (MaintenanceSchedule schedule : content) {
            WorkOrder workOrder = workOrders.get(schedule.getWorkOrderId());
            if (workOrder == null) {
                throw new IllegalStateException("예약에 연결된 WorkOrder가 존재하지 않습니다.");
            }
            names.add(bookingScope(workOrder), schedule.getTechnicianId(), schedule.getRequestedBy());
        }
        names.resolve(memberAuthorizationClient, bearer, MemberNameContext.BOOKING);

        return schedules.map(schedule -> {

            WorkOrder workOrder = workOrders.get(schedule.getWorkOrderId());

            if (workOrder == null) {
                throw new IllegalStateException("예약에 연결된 WorkOrder가 존재하지 않습니다.");
            }

            ScheduleProposal proposal = getCurrentProposal(schedule, proposals);

            return toReadDTO(schedule, workOrder, proposal, userId, now, overdueEndTimes,
                    scheduleNames(names, bookingScope(workOrder), schedule));
        });
    }

    // WorkOrder ID를 모아 일괄 조회
    private Map<Long, WorkOrder> loadWorkOrders(List<MaintenanceSchedule> schedules) {

        Set<Long> ids = schedules.stream().map(MaintenanceSchedule::getWorkOrderId).collect(Collectors.toSet());


        if (ids.isEmpty()) {

            return Map.of();
        }


        return workOrderRepository.findAllById(ids).stream().collect(
                Collectors.toMap(WorkOrder::getId, Function.identity()));
    }


    // 현재 Proposal ID를 모아 일괄 조회
    private Map<Long, ScheduleProposal> loadProposals(List<MaintenanceSchedule> schedules) {

        Set<Long> ids = schedules.stream().map(MaintenanceSchedule::getCurrentProposalId).filter(
                Objects::nonNull).collect(Collectors.toSet());


        if (ids.isEmpty()) {

            return Map.of();
        }


        return proposalRepository.findAllById(ids).stream().collect(
                Collectors.toMap(ScheduleProposal::getId, Function.identity()));
    }


    // 일괄 조회된 Map에서 현재 Proposal 확인
    private ScheduleProposal getCurrentProposal(MaintenanceSchedule schedule, Map<Long, ScheduleProposal> proposals) {

        // 즉시 확정 방식의 예약
        if (schedule.getCurrentProposalId() == null) {

            if (schedule.getStatus().isNegotiating()) {

                throw new IllegalStateException("협의 중인 예약에는 Proposal이 필요합니다.");
            }

            return null;
        }


        ScheduleProposal proposal = proposals.get(schedule.getCurrentProposalId());


        if (proposal == null || !Objects.equals(proposal.getScheduleId(), schedule.getId())) {

            throw new IllegalStateException("예약의 현재 Proposal 연결 정보가 올바르지 않습니다.");
        }


        return proposal;
    }


    // 예약 상세 조회
    private MaintenanceSchedule findSchedule(Long scheduleId) {

        validateRequiredId(scheduleId);


        return scheduleRepository.findById(scheduleId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }


    // WorkOrder 상세 조회
    private WorkOrder findWorkOrder(Long workOrderId) {

        validateRequiredId(workOrderId);


        return workOrderRepository.findById(workOrderId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }


    // 상세 조회 시 현재 Proposal 확인
    private ScheduleProposal findCurrentProposal(MaintenanceSchedule schedule) {

        // 즉시 확정 예약은 Proposal이 존재하지 않음
        if (schedule.getCurrentProposalId() == null) {

            // 협의 중인 예약에는 Proposal이 필수
            if (schedule.getStatus().isNegotiating()) {

                throw new IllegalStateException("협의 중인 예약에는 Proposal이 필요합니다.");
            }

            return null;
        }


        return proposalRepository.findByIdAndScheduleId(schedule.getCurrentProposalId(), schedule.getId()).orElseThrow(
                () -> new IllegalStateException("현재 Proposal 연결 정보가 올바르지 않습니다."));
    }

    // =====================================
    // 10. 조회 전용 DTO 변환
    // =====================================


    private Scope bookingScope(WorkOrder order) {
        return new Scope(order.getOrganizationId(), order.getComplexId(), order.getLocationId());
    }

    private Map<Long, String> scheduleNames(ScopedMemberNames names, Scope scope, MaintenanceSchedule schedule) {
        Map<Long, String> result = new HashMap<>();
        for (Long id : Arrays.asList(schedule.getTechnicianId(), schedule.getRequestedBy())) {
            String name = names.get(scope, id);
            if (name != null) result.put(id, name);
        }
        return result;
    }

    private ScheduleReadDTO toReadDTO(MaintenanceSchedule schedule, WorkOrder workOrder, ScheduleProposal proposal,
                                      Long userId, Instant now, Map<Long, Instant> overdueEndTimes,
                                      Map<Long, String> memberNames) {

        MaintenanceScheduleStatus status = schedule.getStatus();

        // 협의 중인 예약의 데이터 정합성 검증
        if (status.isNegotiating() && (proposal == null || schedule.getNegotiationExpiresAt() == null)) {

            throw new IllegalStateException("협의 중인 예약의 Proposal 또는 만료 시각이 존재하지 않습니다.");
        }


        // 1. 현재 응답 대상 확인
        Long expectedResponderId = switch (status) {

            case PENDING -> schedule.getTechnicianId();

            case COUNTER_PROPOSED -> schedule.getRequestedBy();

            default -> null;
        };


        // 2. 응답 기한 경과 여부
        // Scheduler가 아직 상태를 EXPIRED로 변경하지 않았더라도 기한 경과 시 응답 버튼 비활성화
        boolean responseExpired = status.isNegotiating() && (!now.isBefore(
                schedule.getNegotiationExpiresAt()) || proposal.isExpired(now));


        // 3. 현재 WorkOrder와 예약 기술자 일치 여부
        boolean currentTechnicianMatches = Objects.equals(workOrder.getAssignedTo(), schedule.getTechnicianId());


        // 4. 수락·거절·재제안 가능 여부
        boolean canRespond = status.isNegotiating() && proposal.getStatus().isPending() && !responseExpired && isBookableWorkOrder(
                workOrder) && currentTechnicianMatches && Objects.equals(expectedResponderId,
                                                                         userId) && !Objects.equals(
                proposal.getProposedBy(), userId);


        // 5. 예약 취소 가능 여부
        boolean canCancel = status.isActive() && !responseExpired && accessPolicy.canCancelSchedule(workOrder, schedule,
                                                                                                    userId);


        // 6. 방문 완료 가능 여부
        boolean canComplete = status == MaintenanceScheduleStatus.CONFIRMED && isBookableWorkOrder(
                workOrder) && !now.isBefore(schedule.getStartAt()) && accessPolicy.canCompleteSchedule(workOrder,
                                                                                                       schedule,
                                                                                                       userId);

        // 예정 종료 시각 초과 여부
        boolean overdue = isOverdue(schedule, now);

        // 이전 예약으로 인한 지연 가능성
        boolean delayRisk = hasDelayRisk(schedule, overdueEndTimes, now);

        // 담당 기술자 이름
        String technicianName = schedule.getTechnicianId() != null ? memberNames.get(schedule.getTechnicianId()) : null;


        // 예약 요청자 이름
        String requestedByName = schedule.getRequestedBy() != null ? memberNames.get(schedule.getRequestedBy()) : null;


        // 7. 조회 응답 생성
        return new ScheduleReadDTO(
                schedule.getId(),
                schedule.getWorkOrderId(),
                workOrder.getTitle(),
                workOrder.getOrganizationId(),
                workOrder.getComplexId(),
                workOrder.getLocationId(),
                workOrder.getAssetId(),
                workOrder.getStatus(),
                schedule.getTechnicianId(),
                technicianName,     // 추가
                schedule.getRequestedBy(),
                requestedByName,    // 추가
                schedule.getRequestReason(), // 방문 예약 요청 사항
                schedule.getStartAt(),
                schedule.getEndAt(),
                schedule.getStatus(),
                schedule.getCurrentProposalId(),
                proposal == null ? null : ScheduleProposalResponseDTO.fromEntity(proposal), // 즉시 확정 예약은 Proposal이 존재하지 않음
                expectedResponderId,
                schedule.getNegotiationExpiresAt(),
                schedule.getConfirmedAt(),
                schedule.getCancelledBy(),
                schedule.getCancelledAt(),
                schedule.getCancellationReason(),
                schedule.getCompletedBy(),
                schedule.getCompletedAt(),
                schedule.getCreatedAt(),
                schedule.getUpdatedAt(),
                canRespond,
                canCancel,
                canComplete,
                responseExpired,
                overdue,
                delayRisk);
    }


    // 방문 예약 처리가 가능한 WorkOrder 상태
    private boolean isBookableWorkOrder(WorkOrder workOrder) {

        return workOrder.getStatus() == WorkOrderStatus.ASSIGNED || workOrder.getStatus() == WorkOrderStatus.IN_PROGRESS;
    }

    // 기술자별 당일 미완료 초과 예약의 가장 이른 종료 시각 조회
    private Map<Long, Instant> loadOverdueEndTimes(List<MaintenanceSchedule> schedules, Instant now) {

        // 1. 조회 대상 확정 예약의 기술자 ID 수집
        Set<Long> technicianIds = schedules.stream().filter(
                schedule -> schedule.getStatus() == MaintenanceScheduleStatus.CONFIRMED).map(
                MaintenanceSchedule::getTechnicianId).collect(Collectors.toSet());

        if (technicianIds.isEmpty()) {
            return Map.of();
        }

        // 2. 예약 정책 시간대를 기준으로 당일 시작 시각 계산
        Instant dayStart = now.atZone(bookingProperties.getTimeZone()).toLocalDate().atStartOfDay(
                bookingProperties.getTimeZone()).toInstant();

        // 3. 해당 기술자들의 미완료 초과 예약 일괄 조회
        List<MaintenanceSchedule> overdueSchedules = scheduleRepository.findOverdueSchedules(technicianIds,
                                                                                             MaintenanceScheduleStatus.CONFIRMED,
                                                                                             dayStart, now);

        // 4. 기술자별 가장 이른 미완료 예약 종료 시각 저장
        return overdueSchedules.stream().collect(
                Collectors.toMap(MaintenanceSchedule::getTechnicianId, MaintenanceSchedule::getEndAt,
                                 (first, second) -> first.isBefore(second) ? first : second));
    }

    // 예약 예정 시간 초과 여부
    private boolean isOverdue(MaintenanceSchedule schedule, Instant now) {

        return schedule.getStatus() == MaintenanceScheduleStatus.CONFIRMED && !now.isBefore(schedule.getEndAt());
    }

    // 이전 미완료 예약으로 인한 방문 지연 가능성
    private boolean hasDelayRisk(MaintenanceSchedule schedule, Map<Long, Instant> overdueEndTimes, Instant now) {

        // 확정 예약만 검사
        if (schedule.getStatus() != MaintenanceScheduleStatus.CONFIRMED) {
            return false;
        }

        // 당일 예약만 검사
        var zone = bookingProperties.getTimeZone();

        if (!schedule.getStartAt().atZone(zone).toLocalDate().equals(now.atZone(zone).toLocalDate())) {
            return false;
        }

        // 동일 기술자의 이전 미완료 예약 종료 시각
        Instant previousEndAt = overdueEndTimes.get(schedule.getTechnicianId());

        // 이전 미완료 예약이 없는 경우
        if (previousEndAt == null) {
            return false;
        }

        // 이전 예약 종료 시각이 현재 예약 시작 시각보다
        // 이전이거나 같으면 지연 가능성 표시
        return !previousEndAt.isAfter(schedule.getStartAt());
    }
}