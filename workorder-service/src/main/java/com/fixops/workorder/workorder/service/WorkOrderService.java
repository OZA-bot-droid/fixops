package com.fixops.workorder.workorder.service;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.*;
import com.fixops.workorder.workorder.dto.*;
import com.fixops.workorder.workorder.repository.WorkOrderAssignmentHistoryRepository;
import com.fixops.workorder.workorder.repository.WorkOrderHistoryRepository;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.workorder.repository.WorkOrderCompletionReportRepository;
import com.fixops.workorder.booking.service.BookingLifecycleService;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.workorder.policy.WorkOrderAuthorization;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.workorder.policy.BookingOwnerPolicy;

import com.fixops.workorder.booking.service.WorkOrderBookingSummaryService;
import com.fixops.workorder.booking.dto.WorkOrderBookingSummary;
import com.fixops.workorder.common.client.AssetClient;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;
import com.fixops.workorder.common.security.client.ScopedMemberNames;
import com.fixops.workorder.common.security.client.ScopedMemberNames.Scope;
import lombok.extern.slf4j.Slf4j;

import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Stream;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class WorkOrderService {

    private final ReportRepository reportRepository;
    private final WorkOrderRepository workOrderRepository;
    private final WorkOrderHistoryRepository workOrderHistoryRepository;
    private final WorkOrderAssignmentHistoryRepository workOrderAssignmentHistoryRepository;
    private final BookingLifecycleService bookingLifecycleService;
    private final WorkOrderAuthorization workOrderAuthorization;
    private final BookingOwnerPolicy bookingOwnerPolicy;
    private final WorkOrderBookingSummaryService bookingSummaryService;
    private final AssetClient assetClient;
    private final MemberAuthorizationClient memberAuthorizationClient;
    private final WorkOrderCompletionReportRepository completionReportRepository;

    // 작업지시 작성
    public WorkOrderResponseDTO createWorkOrder(WorkOrderSaveDTO dto, String bearer) {

        // 1. 입력값 검증
        validateSaveFields(dto);

        // 예상 방문 소요시간 검증
        validateEstimatedDuration(dto.getEstimatedDurationMinutes());

        // 2. 작업지시 생성 권한 검증
        AuthorizationDecision decision = workOrderAuthorization.requireCreateOperation(bearer, dto.getOrganizationId(),
                                                                              dto.getComplexId(), dto.getReportId() != null);

        // 3. 실제 생성자 ID 확보
        Long userId = decision.memberId();


        // 기술자가 생성한 작업지시 여부
        boolean technicianCreated = decision.role() == MemberRole.TECHNICIAN;


        // 기술자는 후속 작업지시 생성 불가
        if (technicianCreated && dto.getRelatedWorkOrderId() != null) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        Report report = null;


        // 4. 신고 기반 작업지시 등록
        if (dto.getReportId() != null) {

            // 신고 행 잠금
            report = reportRepository.findForWorkOrderConversion(dto.getReportId()).orElseThrow(
                    () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


            // 신고 상태 및 조직·단지·장소 검증
            validateReportForWorkOrder(report, dto);

        }


        // 5. 연관 작업지시 검증
        validateRelatedWorkOrder(dto.getRelatedWorkOrderId(), dto.getOrganizationId(), dto.getComplexId(),
                                 dto.getLocationId());


        // 실제 장소 유형을 기반으로 예약 주체 결정
        BookingOwnerRole bookingOwnerRole = bookingOwnerPolicy.resolve(bearer, dto.getOrganizationId(),
                                                                       dto.getComplexId(), dto.getLocationId(),
                                                                       report != null, decision.role());

        Long effectiveAssetId = resolveReportedAsset(report, dto.getAssetId());

        // 선택한 설비의 실제 존재 여부 및
        // 조직·단지·장소·활성 상태 검증
        assetClient.validateWorkOrderAsset(
                bearer,
                dto.getOrganizationId(),
                dto.getComplexId(),
                dto.getLocationId(),
                effectiveAssetId
        );

        // 6. 작업지시 생성
        WorkOrder workOrder = WorkOrder.builder()

                .organizationId(dto.getOrganizationId())

                .complexId(dto.getComplexId())

                .locationId(dto.getLocationId())

                .assetId(effectiveAssetId)

                .title(dto.getTitle().trim())

                .description(dto.getDescription())

                // 작업지시 생성자
                .reportedBy(userId)

                .priority(dto.getPriority() == null ? WorkOrderPriority.MEDIUM : dto.getPriority())

                .estimatedDurationMinutes(dto.getEstimatedDurationMinutes())

                .bookingOwnerRole(bookingOwnerRole)

                .status(WorkOrderStatus.REPORTED)

                .relatedWorkOrderId(dto.getRelatedWorkOrderId())

                .build();


        // 7. 기술자 직접 접수인 경우 본인 자동 배정
        if (technicianCreated) {

            workOrder.assign(userId);
        }


        // 8. 작업지시 저장
        WorkOrder saved = workOrderRepository.saveAndFlush(workOrder);


        // 9. 원본 신고와 작업지시 연결
        if (report != null) {

            report.linkWorkOrder(saved.getId());

            // 실제 신고 검토자 기록
            report.review(userId);


            // 기술자 신고 접수라면 신고 상태도 ASSIGNED
            if (technicianCreated) {

                report.changeStatus(ReportStatus.ASSIGNED);
            }
        }


        // 10. 작업지시 최초 생성 이력
        workOrderHistoryRepository.save(new WorkOrderHistory(saved.getId(), null, WorkOrderStatus.REPORTED, userId, decision.role().name()));


        // 11. 기술자 자동 배정 이력
        if (technicianCreated) {

            // 상태 변경 이력
            workOrderHistoryRepository.save(new WorkOrderHistory(saved.getId(), WorkOrderStatus.REPORTED, WorkOrderStatus.ASSIGNED, userId, decision.role().name()));


            // 담당 기술자 배정 이력
            workOrderAssignmentHistoryRepository.save(new WorkOrderAssignmentHistory(saved.getId(), null, userId, userId, decision.role().name()));
        }


        // 12. 작업지시 응답 반환
        return WorkOrderResponseDTO.fromEntity(saved);
    }

    // 조직·단지별 목록 조회
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<WorkOrderResponseDTO> getWorkOrders(String bearer, Long organizationId, Long complexId,
                                                    Long locationId, Long assetId, String title, WorkOrderStatus status,
                                                    WorkOrderPriority priority, Long assignedTo, int page, int size) {
        validatePage(page, size);

        // 필수 조직 ID 검증
        if (organizationId == null || organizationId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 선택적 검색 ID 검증
        validateOptionalId(complexId);
        validateOptionalId(locationId);
        validateOptionalId(assetId);
        validateOptionalId(assignedTo);

        // 제목 검색어 검증
        String keyword = title == null ? "" : title.trim();

        if (keyword.length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // ADMIN 및 조직·단지 접근 권한
        workOrderAuthorization.requireAdminRead(bearer, organizationId, complexId);

        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));

        return toBookingReadPage(
                workOrderRepository.searchWorkOrders(
                        organizationId,
                        complexId,
                        locationId,
                        assetId,
                        status,
                        priority,
                        assignedTo,
                        keyword,
                        pageable
                ), bearer
        );
    }

    // 작업지시 상세 조회
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkOrderResponseDTO getWorkOrder(Long id, String bearer) {

        // 1. 작업지시 조회
        WorkOrder workOrder = findWorkOrder(id);

        // 2. ADMIN 또는 해당 작업 담당 TECHNICIAN
        workOrderAuthorization.requireReadOperation(bearer, workOrder);

        // 3. 연관 작업지시 제목 조회
        String relatedWorkOrderTitle = findRelatedWorkOrderTitle(workOrder);

        // 4. 작업 시작 가능 여부 확인
        BookingLifecycleService.WorkStartDecision startDecision = bookingLifecycleService.getWorkStartDecision(
                workOrder);

        // 5. 등록자 및 담당 기술자 이름 조회
        Map<Long, String> memberNames = resolveWorkOrderMemberNames(bearer, workOrder);

        // 6. 등록자 이름
        String reportedByName = workOrder.getReportedBy() != null ? memberNames.get(workOrder.getReportedBy()) : null;

        // 7. 담당 기술자 이름
        String assignedToName = workOrder.getAssignedTo() != null ? memberNames.get(workOrder.getAssignedTo()) : null;

        // 8. 작업지시 상세 응답 반환
        return WorkOrderResponseDTO.fromEntity(
                workOrder,
                relatedWorkOrderTitle,
                startDecision.allowed(),
                startDecision.unavailableReason(),
                bookingSummaryService.getSummaries(List.of(workOrder)).get(workOrder.getId()),
                reportedByName,
                assignedToName).withCompletionReport(workOrder.getStatus() == WorkOrderStatus.COMPLETED
                        ? completionReportRepository.findByWorkOrderId(workOrder.getId())
                            .map(WorkCompletionReportDTO::fromEntity).orElse(null)
                        : null);
    }

    // 작업자 배정 또는 재배정
    public WorkOrderResponseDTO assignWorkOrder(Long id, WorkOrderAssignDTO dto, String bearer) {

        // 1. 기본 입력값 검증
        validateAssignFields(dto);


        // 2. 기존 작업지시 잠금
        WorkOrder workOrder = findWorkOrderForUpdate(id);

        // 관리자 인증 및 인가
        AuthorizationDecision decision = workOrderAuthorization.requireAssignmentOperation(bearer, workOrder, dto.getTechnicianId());

        Long userId = decision.memberId();


        // 3. 버전 및 배정 가능한 상태 검증
        validateVersion(workOrder, dto.getExpectedVersion());

        // 기존 배정 가능 상태 검증
        validateAssignableStatus(workOrder);


        // 4. 기존 담당 기술자 ID
        Long previousTechnicianId = workOrder.getAssignedTo();


        // 5. 최초 배정 여부
        boolean initialAssign = workOrder.getStatus() == WorkOrderStatus.REPORTED;


        // 6. 이미 같은 기술자에게 배정되어 있다면 거부
        if (Objects.equals(previousTechnicianId, dto.getTechnicianId())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 7. 재배정이라면 기존 활성 예약 자동 취소
        if (!initialAssign) {

            bookingLifecycleService.cancelForReassignment(workOrder, userId);
        }


        // 8. 최초 배정 시 연결된 Report 상태 동기화
        if (initialAssign) {

            syncReportStatus(workOrder.getId(), WorkOrderStatus.ASSIGNED);
        }


        // 9. WorkOrder 담당 기술자 배정 또는 재배정
        workOrder.assign(dto.getTechnicianId());


        // 10. 최초 배정 시 상태 변경 이력 저장
        if (initialAssign) {

            workOrderHistoryRepository.save(new WorkOrderHistory(workOrder.getId(), WorkOrderStatus.REPORTED, WorkOrderStatus.ASSIGNED, userId, decision.role().name()));
        }


        // 11. 최초 배정 및 재배정 이력 저장
        workOrderAssignmentHistoryRepository.save(new WorkOrderAssignmentHistory(workOrder.getId(), previousTechnicianId, dto.getTechnicianId(), userId, decision.role().name()));


        // 12. 변경사항 DB 반영 및 버전 충돌 확인
        workOrderRepository.flush();


        // 13. 변경된 작업지시 응답 반환
        return WorkOrderResponseDTO.fromEntity(workOrder);
    }

    // 작업 상태 변경
    public WorkOrderResponseDTO changeWorkOrderStatus(Long id, WorkOrderStatusDTO dto, String bearer) {

        // 1. 기본 입력값 검증
        validateStatusFields(dto);


        // 2. WorkOrder 비관적 락 조회
        WorkOrder workOrder = findWorkOrderForUpdate(id);

        // 역할 및 담당 기술자 관계 검증
        AuthorizationDecision decision = workOrderAuthorization.requireStatusChange(bearer, workOrder, dto.getStatus());
        Long userId = decision.memberId();

        // 3. 버전 검증(낙관적 락)
        validateVersion(workOrder, dto.getExpectedVersion());

        // 4. 상태 전이 가능 여부 검증
        validateStatusTransition(workOrder, dto.getStatus());


        // 5. 기존 상태와 변경할 상태
        WorkOrderStatus previous = workOrder.getStatus();

        WorkOrderStatus next = dto.getStatus();


        // 6. WorkOrder 상태 변경에 따른 Booking 정합성 처리
        switch (next) {

            // 작업 시작 - 예약 상태 및 방문 시작 시각 검증
            case IN_PROGRESS -> bookingLifecycleService.validateScheduleForWorkStart(workOrder);


            // 작업지시 취소 - 기존 활성 예약 자동 취소
            case CANCELLED -> bookingLifecycleService.cancelForWorkOrderCancellation(workOrder, userId);


            // 작업지시 완료 - 활성 예약이 없어야 함
            case COMPLETED -> bookingLifecycleService.completeScheduleForWorkCompletion(workOrder, userId);


            // 나머지 상태 변경
            default -> {

                // 예약에 대한 별도 변경 없음
            }
        }


        // 7. 연결된 Report 상태 동기화
        syncReportStatus(workOrder.getId(), next);


        // 8. 상태와 별도 작업 보고서를 동일 트랜잭션에서 저장한다.
        workOrder.changeStatus(next);
        WorkOrderCompletionReport completionReport = null;
        if (next == WorkOrderStatus.COMPLETED) {
            completionReport = new WorkOrderCompletionReport(workOrder.getId(),
                    dto.getFailureCause(), dto.getWorkContent(), userId, Instant.now());
            completionReportRepository.save(completionReport);
        }


        // 9. 상태 변경 이력 저장
        workOrderHistoryRepository.save(new WorkOrderHistory(workOrder.getId(), previous, next, userId, decision.role().name()));


        // 10. 변경사항 DB 반영 및 버전 충돌 확인
        workOrderRepository.flush();


        // 11. 변경된 작업지시 응답 반환
        return WorkOrderResponseDTO.fromEntity(workOrder)
                .withCompletionReport(WorkCompletionReportDTO.fromEntity(completionReport));
    }

    // 작업지시 상태 변경 이력 조회
    @Transactional(readOnly = true)
    public List<WorkOrderHistoryResponseDTO> getWorkOrderHistory(Long id, String bearer) {

        // 1. 작업지시 조회
        WorkOrder workOrder = findWorkOrder(id);

        // 2. 작업지시 조회 권한 검증
        workOrderAuthorization.requireReadOperation(bearer, workOrder);

        // 3. 상태 변경 이력 조회
        List<WorkOrderHistory> histories = workOrderHistoryRepository.findByWorkOrderIdOrderByCreatedAtAscIdAsc(
                workOrder.getId());

        // 4. 상태 변경자 ID 수집
        List<Long> memberIds = histories.stream()
                .map(WorkOrderHistory::getChangedBy)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        // 5. 상태 변경자 이름 일괄 조회
        Map<Long, String> memberNames = resolveHistoryMemberNames(bearer, workOrder, memberIds);

        // 6. 변경자 이름을 포함한 DTO 반환
        return histories.stream().map(history -> {
                    Long changedBy = history.getChangedBy();
                    String changedByName = changedBy != null ? memberNames.get(changedBy) : null;
                    return WorkOrderHistoryResponseDTO.fromEntity(history, changedByName);
                }).toList();
    }

    // 상태 동기화 용
    private void syncReportStatus(Long workOrderId, WorkOrderStatus workOrderStatus) {
        // 잠금 조회 메서드인 findByWorkOrderIdForUpdate 사용
        reportRepository.findByWorkOrderIdForUpdate(workOrderId).ifPresent(report -> {

            ReportStatus nextStatus = ReportStatus.valueOf(workOrderStatus.name());

            report.changeStatus(nextStatus);
        });
    }


    // 작업자 배정·재배정 이력 조회
    @Transactional(readOnly = true)
    public List<WorkOrderAssignmentHistoryResponseDTO> getAssignmentHistory(Long id, String bearer) {

        WorkOrder workOrder = findWorkOrder(id);

        // 관리자 작업지시 조회 권한 확인
        workOrderAuthorization.requireAdminRead(bearer, workOrder.getOrganizationId(), workOrder.getComplexId());

        List<WorkOrderAssignmentHistory> histories =
                workOrderAssignmentHistoryRepository.findByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrder.getId());
        List<Long> memberIds = histories.stream()
                .flatMap(history -> Stream.of(history.getFromTechnicianId(), history.getToTechnicianId(), history.getChangedBy()))
                .filter(Objects::nonNull).distinct().toList();
        ScopedMemberNames names = new ScopedMemberNames();
        Scope scope = workOrderScope(workOrder);
        names.add(scope, memberIds.toArray(Long[]::new));
        names.resolve(memberAuthorizationClient, bearer, MemberNameContext.WORKORDER);
        return histories.stream().map(history -> WorkOrderAssignmentHistoryResponseDTO.fromEntity(history,
                names.get(scope, history.getFromTechnicianId()), names.get(scope, history.getToTechnicianId()),
                names.get(scope, history.getChangedBy()))).toList();
    }

    // 작업자(TECHNICIAN) 본인에게 배정된 작업 조회
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<WorkOrderResponseDTO> getMyWorkOrders(String bearer, Long organizationId, Long complexId, Long locationId,
                                                      Long assetId, String title, WorkOrderStatus status, WorkOrderPriority priority, int page, int size) {
        // 페이지 검증
        validatePage(page, size);

        // 필수 조직 ID 검증
        if (organizationId == null || organizationId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 선택적 ID 검증
        validateOptionalId(complexId);
        validateOptionalId(locationId);
        validateOptionalId(assetId);

        // 제목 검색어 처리
        String keyword = title == null ? "" : title.trim();

        if (keyword.length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // TECHNICIAN 역할 및 조직·단지 권한 확인
        AuthorizationDecision decision = workOrderAuthorization.requireTechnician(bearer, organizationId, complexId);

        // 인증된 기술자 ID
        Long userId = decision.memberId();

        // 최신순 조회
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));

        return toBookingReadPage(
                workOrderRepository.searchWorkOrders(
                        organizationId,
                        complexId,
                        locationId,
                        assetId,
                        status,
                        priority,
                        userId,
                        keyword,
                        pageable
                ), bearer
        );
    }


    // 작업지시 상태 변경용 비관적 락 조회
    private WorkOrder findWorkOrderForUpdate(Long id) {

        // 작업지시 ID 유효성 검증
        if (id == null || id <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // WorkOrder 행에 비관적 쓰기 잠금 획득
        return workOrderRepository.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    // 작업지시 목록의 예약 상태 일괄 조회 및 DTO 변환
    private Page<WorkOrderResponseDTO> toBookingReadPage(Page<WorkOrder> page, String bearer) {

        Map<Long, WorkOrderBookingSummary> summaries = bookingSummaryService.getSummaries(page.getContent());
        ScopedMemberNames names = new ScopedMemberNames();
        for (WorkOrder order : page.getContent()) {
            names.add(workOrderScope(order), order.getReportedBy(), order.getAssignedTo());
        }
        names.resolve(memberAuthorizationClient, bearer, MemberNameContext.WORKORDER);

        return page.map(order -> WorkOrderResponseDTO.fromEntity(order, null, null, null, summaries.get(order.getId()),
                names.get(workOrderScope(order), order.getReportedBy()),
                names.get(workOrderScope(order), order.getAssignedTo())));
    }

    private Scope workOrderScope(WorkOrder order) {
        return new Scope(order.getOrganizationId(), order.getComplexId(), order.getLocationId());
    }

    // 작업지시 상세 표시용 관련 회원 이름 조회
    private Map<Long, String> resolveWorkOrderMemberNames(String bearer, WorkOrder workOrder) {

        try {

            return memberAuthorizationClient.getMemberNames(
                    bearer,
                    workOrder.getOrganizationId(),
                    workOrder.getComplexId(),
                    workOrder.getLocationId(),
                    MemberNameContext.WORKORDER,
                    workOrder.getReportedBy(),
                    workOrder.getAssignedTo());

        } catch (BusinessException ex) {

            // 이름 조회 서비스 장애 시 기존 작업지시 상세 유지
            if (ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE) {

                log.warn("작업지시 관련 회원 이름 조회 실패. workOrderId={}", workOrder.getId());

                return Map.of();
            }

            // 인증·인가 및 입력값 오류는 기존 방식으로 처리
            throw ex;
        }
    }

    // 작업지시 상태 이력 관련 회원 이름 조회
    private Map<Long, String> resolveHistoryMemberNames(String bearer, WorkOrder workOrder, List<Long> memberIds) {

        // 1. 조회할 회원이 없는 경우
        if (memberIds.isEmpty()) {

            return Map.of();
        }

        Map<Long, String> names = new HashMap<>();

        // Member API 최대 조회 건수
        final int batchSize = 50;

        try {
            // 2. 최대 50명 단위로 일괄 조회
            for (int i = 0; i < memberIds.size(); i += batchSize) {

                int end = Math.min(i + batchSize, memberIds.size());

                Long[] batch = memberIds.subList(i, end).toArray(Long[]::new);

                // 3. 회원 이름 조회 결과 병합
                names.putAll(memberAuthorizationClient.getMemberNames(
                                bearer,
                                workOrder.getOrganizationId(),
                                workOrder.getComplexId(),
                                workOrder.getLocationId(),
                                MemberNameContext.WORKORDER,
                                batch));
            }

        } catch (BusinessException ex) {

            // 이름 조회 서비스 장애 시 기존 상태 이력 유지
            if (ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE) {

                log.warn("상태 변경자 이름 조회 실패. workOrderId={}", workOrder.getId());

                return Map.of();
            }

            // 기존 인증·인가 오류 처리 유지
            throw ex;
        }

        // 4. 조회 결과 반환
        return Map.copyOf(names);
    }


    //    ==============================
    //
    //        검증 관련
    //
    //    ==============================

    // Gateway에서 확인된 사용자 ID의 필수값만 검증
    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
    }


    // 선택적인 ID 검증
    private void validateOptionalId(Long id) {
        if (id != null && id <= 0) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT
            );
        }
    }

    // 작업 생성 DTO 기본 검증
    private void validateSaveFields(WorkOrderSaveDTO dto) {

        // 요청 데이터가 없는 경우
        if (dto == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 신고 ID 검증
        // 신고 기반 등록 시 양수 ID 필요
        // 관리자 직접 등록 시 null 허용
        if (dto.getReportId() != null && dto.getReportId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 조직 ID 검증
        // 작업지시는 반드시 특정 조직에 소속되어야 함
        if (dto.getOrganizationId() == null || dto.getOrganizationId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 단지 ID 검증
        // 공장 조직에서는 null 허용
        validateOptionalId(dto.getComplexId());

        // 장소 ID 검증
        // 작업 위치는 필수 입력값
        if (dto.getLocationId() == null || dto.getLocationId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 작업지시 제목 검증
        // 제목은 필수이며, 공백만 입력하거나 200자를 초과할 수 없음
        if (dto.getTitle() == null || dto.getTitle().isBlank()
                || dto.getTitle().length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 설비 ID 검증
        // 설비 지정은 선택사항이며, 입력된 경우 양수 ID여야 함
        if (dto.getAssetId() != null && dto.getAssetId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 연관 작업지시 ID 검증
        // 다른 작업지시와 연결하는 것은 선택사항이며,
        // 입력된 경우 양수 ID여야 함
        if (dto.getRelatedWorkOrderId() != null
                && dto.getRelatedWorkOrderId() <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

    }

    // 신고 기반 작업지시 등록 검증
    static Long resolveReportedAsset(Report report, Long requestedAssetId) {
        if (report == null || report.getAssetId() == null) return requestedAssetId;
        if (requestedAssetId != null && !Objects.equals(report.getAssetId(), requestedAssetId))
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        return report.getAssetId();
    }

    private void validateReportForWorkOrder(Report report, WorkOrderSaveDTO dto) {

        // 접수 상태가 아니거나 이미 작업지시가 연결된 신고는 등록 불가
        if (report.getStatus() != ReportStatus.REPORTED
                || report.getWorkOrderId() != null) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }

        // 원본 신고와 조직 및 발생 위치 일치 여부
        if (!Objects.equals(report.getOrganizationId(), dto.getOrganizationId())
                || !Objects.equals(report.getComplexId(), dto.getComplexId())
                || !Objects.equals(report.getLocationId(), dto.getLocationId())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // locationId 변경을 허용하는 경우
        // TODO: Asset 서비스에서 변경된 장소가 해당 단지에 속하는지 검증
    }

    // 연관 작업지시 유효성 검증
    private void validateRelatedWorkOrder(Long relatedId, Long organizationId, Long complexId, Long locationId) {

        // 일반 신규 작업지시는 연관 작업지시가 없음
        if (relatedId == null) {
            return;
        }

        // 기존 작업지시 조회
        WorkOrder related = findWorkOrder(relatedId);

        // 조직 일치 여부 검증
        // 아파트: 동일한 단지 ID 필요
        // 공장: complexId가 모두 null이면 통과
        // 작업 위치 일치 여부 검증
        if (!Objects.equals(related.getOrganizationId(), organizationId) || !Objects.equals(related.getComplexId(), complexId)
                            || !Objects.equals(related.getLocationId(), locationId)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 완료 또는 취소된 작업지시만 후속 작업 등록 허용
        if (related.getStatus() != WorkOrderStatus.COMPLETED && related.getStatus() != WorkOrderStatus.CANCELLED) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }

    // 연관 작업지시 제목 조회
    private String findRelatedWorkOrderTitle(WorkOrder workOrder) {

        Long relatedWorkOrderId = workOrder.getRelatedWorkOrderId();

        // 연관 작업지시가 없는 경우
        if (relatedWorkOrderId == null) {

            return null;
        }

        // 연관 작업지시 조회 및 조직·단지·장소 일치 검증
        return workOrderRepository.findById(relatedWorkOrderId).filter(
                related -> Objects.equals(related.getOrganizationId(), workOrder.getOrganizationId()) && Objects.equals(
                        related.getComplexId(), workOrder.getComplexId()) && Objects.equals(related.getLocationId(),
                                                                                            workOrder.getLocationId())).map(
                WorkOrder::getTitle).orElse(null);
    }


    // 조직·단지 검색 조건 기본 검증
    private void validateScope(Long organizationId, Long complexId) {
        if (organizationId == null || organizationId <= 0 || complexId == null || complexId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 예상 방문 소요시간 검증
    private void validateEstimatedDuration(Integer minutes) {

        if (minutes == null || minutes < 30 || minutes > 480 || minutes % 30 != 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 페이지 범위 제한
    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 작업지시 존재 확인
    private WorkOrder findWorkOrder(Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        return workOrderRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    // 작업자 배정 DTO 및 현재 상태 검증
    private void validateAssignFields(WorkOrderAssignDTO dto) {
        if (dto == null || dto.getTechnicianId() == null || dto.getTechnicianId() <= 0 || dto.getExpectedVersion() == null || dto.getExpectedVersion() < 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    private void validateAssignableStatus(WorkOrder workOrder) {
        if (workOrder.getStatus() != WorkOrderStatus.REPORTED && workOrder.getStatus() != WorkOrderStatus.ASSIGNED) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }

    // 상태 변경 DTO 검증
    private void validateStatusFields(WorkOrderStatusDTO dto) {
        if (dto == null || dto.getStatus() == null || dto.getExpectedVersion() == null || dto.getExpectedVersion() < 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        String failureCause = dto.getFailureCause();
        String workContent = dto.getWorkContent();
        if (dto.getStatus() == WorkOrderStatus.COMPLETED) {
            if (failureCause == null || failureCause.isBlank() || failureCause.length() > 2000
                    || workContent == null || workContent.isBlank() || workContent.length() > 2000) {
                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }
        } else if (failureCause != null || workContent != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 버전 검사 (실제 동시 경합은 JPA @Version도 검사)
    private void validateVersion(WorkOrder workOrder, Long expectedVersion) {
        if (!Objects.equals(workOrder.getVersion(), expectedVersion)) {
            throw new BusinessException(ErrorCode.RESOURCE_VERSION_CONFLICT);
        }
    }

    // 문서 상태 전이 규칙만 확인 (역할·조직 검증은 향후 연동)
    private void validateStatusTransition(WorkOrder workOrder, WorkOrderStatus next) {
        WorkOrderStatus current = workOrder.getStatus();
        boolean allowed = switch (current) {
            case REPORTED -> next == WorkOrderStatus.REJECTED || next == WorkOrderStatus.CANCELLED;
            case ASSIGNED -> next == WorkOrderStatus.IN_PROGRESS || next == WorkOrderStatus.CANCELLED;
            case IN_PROGRESS -> next == WorkOrderStatus.COMPLETED || next == WorkOrderStatus.CANCELLED;
            case COMPLETED, REJECTED, CANCELLED -> false;
        };
        if (!allowed) throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        if (next == WorkOrderStatus.IN_PROGRESS && workOrder.getAssignedTo() == null) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }
}
