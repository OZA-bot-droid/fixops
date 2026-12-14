package com.fixops.workorder.report.service;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.report.dto.ReportRejectDTO;
import com.fixops.workorder.report.dto.ReportResponseDTO;
import com.fixops.workorder.report.dto.ReportSaveDTO;
import com.fixops.workorder.report.dto.ReportUpdateDTO;
import com.fixops.workorder.report.policy.ReportAuthorization;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ReportBookingState;

import com.fixops.workorder.booking.policy.ReportBookingDisplayPolicy;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.common.client.AssetClient;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;
import com.fixops.workorder.common.security.client.ScopedMemberNames;
import com.fixops.workorder.common.security.client.ScopedMemberNames.Scope;

import org.springframework.transaction.annotation.Isolation;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.Locale;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ReportService {

    private final ReportRepository reportRepository;
    private final ReportAuthorization reportAuthorization;
    private final WorkOrderRepository workOrderRepository;
    private final MaintenanceScheduleRepository scheduleRepository;
    private final ReportBookingDisplayPolicy reportBookingDisplayPolicy;
    private final AssetClient assetClient;

    // 회원 이름 조회 Client
    private final MemberAuthorizationClient memberAuthorizationClient;

    // 유저 신고 등록
    public ReportResponseDTO createReport(ReportSaveDTO reportSaveDTO, String bearer) {

        // 입력값 검증
        if (reportSaveDTO == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // Member 인증 및 인가 검증
        AuthorizationDecision decision = reportAuthorization.requireCreate(bearer, reportSaveDTO.getOrganizationId(),
                                                                        reportSaveDTO.getComplexId(), reportSaveDTO.getLocationId());

        // 인증된 사용자 ID 확보
        Long userId = decision.memberId();

        // dto 값 검증 및 권한 검증
        validateCreateReport(reportSaveDTO, userId);
        var asset = validateReportTarget(bearer, reportSaveDTO.getOrganizationId(), reportSaveDTO.getComplexId(),
                reportSaveDTO.getLocationId(), reportSaveDTO.getAssetId(), decision);

        Report report = reportSaveDTO.toEntity(userId);
        bindReportedAsset(report, asset);
        report.bindOccupancy(decision.occupancyVersion(),decision.homeLocationId());

        Report saved = reportRepository.save(report);

        return ReportResponseDTO.fromEntity(saved);
    }

    // 유저 신고 조회
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ReportResponseDTO> getMyReport(String bearer, Long organizationId, Long complexId, Long locationId, String title,
                                    String status, int page, int size) {
        return getMyReport(bearer, organizationId, complexId, locationId, title, status, page, size, false);
    }

    // 기존 locationId 필터는 유지하되 입주민 화면만 현재 입주 기간의 전체 신고를 요청할 수 있다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ReportResponseDTO> getMyReport(String bearer, Long organizationId, Long complexId, Long locationId,
                                              String title, String status, int page, int size, boolean includePublicFacilities) {

        validateId(organizationId);
        validateOptionalId(complexId);
        validateOptionalId(locationId);


        // 1. 페이지 검증
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. 제목 검색어 처리
        String keyword = title == null ? "" : title.trim();

        if (keyword.length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        boolean hasTitle = !keyword.isEmpty();

        // 4. 상태 필터 처리
        ReportStatus reportStatus = parseReportStatus(status);

        boolean hasStatus = reportStatus != null;


        // Member 권한 확인
        AuthorizationDecision decision = reportAuthorization.requireCreate(bearer, organizationId, complexId, locationId);

        Long userId = decision.memberId();

        // 최신순 정렬
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(
                Sort.by(Sort.Direction.DESC, "id")));

        Page<Report> result;
        if (includePublicFacilities) {
            // locationId는 신고 대상이 아니라 인증된 본인 세대 ID여야 한다.
            if (!"HOUSEHOLD".equals(decision.accountType()) || !Boolean.TRUE.equals(decision.allowed())
                    || !decision.matchesResource(new com.fixops.workorder.common.security.dto.AuthorizationScope(
                            organizationId, complexId, locationId))
                    || !Objects.equals(locationId, decision.homeLocationId())) {
                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
            result = reportRepository.findMyReportsForHomeOccupancy(userId, organizationId, complexId,
                    decision.homeLocationId(), decision.occupancyVersion(), reportStatus, keyword, pageable);
        } else {
            result = decision.occupancyVersion() == null
                    ? reportRepository.findMyReportsInScope(userId, organizationId, complexId, locationId, reportStatus, keyword, pageable)
                    : reportRepository.findMyReportsForOccupancy(userId, organizationId, complexId, locationId, decision.occupancyVersion(), reportStatus, keyword, pageable);
        }

        return toReadPage(result, decision.role() == MemberRole.USER, bearer,
                decision.role() == MemberRole.USER ? MemberNameContext.REPORT_OWNER : MemberNameContext.REPORT_STAFF);
    }

    // 신고 수정
    public ReportResponseDTO updateReport(Long reportId, ReportUpdateDTO dto, String bearer) {
        validateId(reportId);

        // 2. DTO null 검증
        if (dto == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. DTO 입력값 검증
        validateReportFields(dto.getLocationId(), dto.getTitle());

        // 신고 잠금 획득
        Report report = reportRepository.findForWorkOrderConversion(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 본인 신고 및 변경할 장소 접근 권한 검증
        AuthorizationDecision decision = reportAuthorization.requireUpdate(bearer, report, dto.getLocationId());

        Long userId = decision.memberId();

        // 수정 가능 상태 검증
        validateEditableReportState(report);

        // 기존 공용설비 신고에서 제목/내용만 수정하는 호환 요청은 설비를 유지한다.
        Long targetAssetId = dto.getAssetId();
        if (targetAssetId == null && Objects.equals(report.getLocationId(), dto.getLocationId()))
            targetAssetId = report.getAssetId();
        var asset = validateReportTarget(bearer, report.getOrganizationId(), report.getComplexId(),
                dto.getLocationId(), targetAssetId, decision);

        // 6. 신고 수정 (장소/설비를 함께 변경)
        report.updateReport(dto.getLocationId(), dto.getTitle(), dto.getDescription());
        bindReportedAsset(report, asset);

        // 7. 변경사항 DB 반영
        reportRepository.flush();

        // 8. DTO 반환
        return ReportResponseDTO.fromEntity(report);
    }

    // 신고 취소
    public ReportResponseDTO cancelReport(Long reportId, String bearer) {
        validateId(reportId);

        Report report = reportRepository.findForWorkOrderConversion(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        // 본인 신고 권한 검증
        reportAuthorization.requireOwner(bearer, report);

        // 기존 취소 가능 상태 검증
        validateEditableReportState(report);

        report.changeStatus(ReportStatus.CANCELLED);

        // flush 호출 - DTO로 변환하는 시점에 최신 updatedAt 값을 포함하기 위해 사용.
        reportRepository.flush();

        return ReportResponseDTO.fromEntity(report);
    }

    // 관리자 및 기술자 신고 목록 조회
    // 기술자는 요청 파라미터로 다른 상태를 전달하더라도 REPORTED 상태의 미접수 신고만 조회
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ReportResponseDTO> getAdminReports(String bearer, Long organizationId, Long complexId, Long locationId,
                                                   String title, String status, int page, int size) {

        // 필수 조직 ID 및 선택적 ID 검증
        validateId(organizationId);
        validateOptionalId(complexId);
        validateOptionalId(locationId);


        // 페이지 검증
        if (page < 0 || size < 1 || size > 100) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 제목 검색어 처리
        String keyword = title == null ? "" : title.trim();

        if (keyword.length() > 200) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 관리자 또는 기술자 권한 검증
        AuthorizationDecision decision = reportAuthorization.requireStaffRead(bearer, organizationId, complexId);


        // 페이지 및 정렬 설정
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(
                Sort.by(Sort.Direction.DESC, "id")));


        // 기술자: 접수 가능한 신고만 조회
        if (decision.role() == MemberRole.TECHNICIAN) {

            return toReadPage(
                    reportRepository.findAvailableReports(organizationId, complexId, locationId, ReportStatus.REPORTED,
                                                          keyword, pageable), false, bearer, MemberNameContext.REPORT_STAFF);
        }


        // 관리자: 기존 상태 필터 유지
        ReportStatus reportStatus = parseReportStatus(status);


    // 관리자 신고 목록에도 방문 예약 상태 포함
        return toReadPage(
                reportRepository.findAdminReports(organizationId, complexId, locationId, reportStatus, keyword,
                        pageable), decision.role() == MemberRole.ADMIN, bearer, MemberNameContext.REPORT_STAFF);
    }

    // 신고 상세 조회
    @Transactional(readOnly = true)
    public ReportResponseDTO getMyReportDetail(Long reportId, String bearer) {
        validateId(reportId);

        // 1. Report 조회
        Report report = reportRepository.findById(reportId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 2. Member 인증·인가 및 신고 소유권 검증
        reportAuthorization.requireOwner(bearer, report);

        // 3. 회원 이름을 포함한 신고 상세 반환
        return toReadDTO(report, bearer, MemberNameContext.REPORT_OWNER);
    }

    // 신고 반려
    public ReportResponseDTO rejectReport(Long reportId, ReportRejectDTO dto, String bearer) {
        validateId(reportId);

        if (dto == null || dto.getReason() == null || dto.getReason().isBlank() || dto.getReason().length() > 1000) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 기존 신고 잠금
        Report report = reportRepository.findForWorkOrderConversion(reportId).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        // ADMIN 인증 및 인가
        AuthorizationDecision decision = reportAuthorization.requireAdmin(bearer, report);
        Long userId = decision.memberId();

        // 상태 검증
        if (report.getStatus() != ReportStatus.REPORTED || report.getWorkOrderId() != null) {
            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }

        report.reject(userId, dto.getReason().trim());

        reportRepository.flush();

        return ReportResponseDTO.fromEntity(report);
    }

    // 관리자 및 기술자 신고 상세 조회
    @Transactional(readOnly = true)
    public ReportResponseDTO getAdminReportDetail(Long reportId, String bearer) {

        validateId(reportId);


        // 1. 신고 조회
        Report report = reportRepository.findById(reportId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 2. 관리자 또는 기술자의 신고 조회 권한 검증
        reportAuthorization.requireStaffRead(bearer, report);


        // 3. 관련 회원 이름을 포함한 DTO 반환
        return toReadDTO(report, bearer, MemberNameContext.REPORT_STAFF);
    }

    // 관련 회원 이름을 포함한 신고 단건 조회용 메서드
    private ReportResponseDTO toReadDTO(Report report, String bearer, MemberNameContext context) {

        String workOrderTitle = null;


        // 1. 연결된 작업지시 제목 조회
        if (report.getWorkOrderId() != null) {

            workOrderTitle = workOrderRepository.findById(report.getWorkOrderId()).filter(
                    order -> matchesScope(report, order)).map(WorkOrder::getTitle).orElse(null);
        }


        // 2. 신고자 및 검토자 이름 조회
        Map<Long, String> names = resolveReportMemberNames(report, bearer, context);


        // 3. 신고자 이름 확인
        String reportedByName = report.getReportedBy() != null ? names.get(report.getReportedBy()) : null;


        // 4. 검토자 이름 확인
        String reviewedByName = report.getReviewedBy() != null ? names.get(report.getReviewedBy()) : null;


        // 5. 이름을 포함한 DTO 반환
        return ReportResponseDTO.fromEntity(report, workOrderTitle, null, reportedByName, reviewedByName);
    }

    // 신고 목록 및 방문 예약 상태 일괄 조회
    private Page<ReportResponseDTO> toReadPage(Page<Report> reports, boolean includeBookingState,
                                                String bearer, MemberNameContext context) {
        ScopedMemberNames names = new ScopedMemberNames();
        for (Report report : reports.getContent()) {
            names.add(reportScope(report), report.getReportedBy(), report.getReviewedBy());
        }
        names.resolve(memberAuthorizationClient, bearer, context);

        // 1. 연결된 작업지시 ID 수집
        var workOrderIds = reports.getContent().stream().map(Report::getWorkOrderId).filter(
                Objects::nonNull).distinct().toList();

        // 2. 작업지시 일괄 조회
        Map<Long, WorkOrder> orders = workOrderRepository.findAllById(workOrderIds).stream().collect(
                Collectors.toMap(WorkOrder::getId, order -> order));

        // 3. 신고와 업무 범위가 일치하는 작업지시만 선택
        var scopedWorkOrderIds = reports.getContent().stream().filter(report -> {

            WorkOrder order = orders.get(report.getWorkOrderId());

            return order != null && matchesScope(report, order);
        }).map(Report::getWorkOrderId).distinct().toList();

        // 4. 활성 예약 일괄 조회
        Map<Long, MaintenanceSchedule> activeSchedules = includeBookingState && !scopedWorkOrderIds.isEmpty()

                ? scheduleRepository.findByWorkOrderIdInAndStatusIn(scopedWorkOrderIds,
                MaintenanceScheduleStatus.activeStatuses()).stream().collect(
                Collectors.toMap(MaintenanceSchedule::getWorkOrderId, schedule -> schedule))

                : Map.of();

        // 5. 작업지시별 최근 예약 일괄 조회
        Map<Long, MaintenanceSchedule> latestSchedules = includeBookingState && !scopedWorkOrderIds.isEmpty()

                ? scheduleRepository.findLatestSchedulesByWorkOrderIds(scopedWorkOrderIds).stream().collect(
                Collectors.toMap(MaintenanceSchedule::getWorkOrderId, schedule -> schedule))

                : Map.of();

        // 6. 신고 목록 DTO 변환
        return reports.map(report -> {

            WorkOrder order = orders.get(report.getWorkOrderId());

            // 업무 범위 검증
            if (order != null && !matchesScope(report, order)) {

                order = null;
            }

            String title = order != null ? order.getTitle() : null;

            ReportBookingState bookingState = null;

            // 일반 사용자 및 관리자 신고 목록의 예약 상태 계산
            if (includeBookingState) {

                MaintenanceSchedule activeSchedule = null;

                MaintenanceSchedule latestSchedule = null;

                if (order != null) {

                    activeSchedule = activeSchedules.get(order.getId());

                    latestSchedule = latestSchedules.get(order.getId());
                }

                bookingState = reportBookingDisplayPolicy.resolve(report, order, activeSchedule, latestSchedule);
            }

            Scope scope = reportScope(report);
            return ReportResponseDTO.fromEntity(report, title, bookingState,
                    names.get(scope, report.getReportedBy()), names.get(scope, report.getReviewedBy()));
        });
    }

//    ==============================
//
//        검증 관련 및 공통
//
//    ==============================


    // 신고 상태 문자열을 ReportStatus Enum으로 변환
    private ReportStatus parseReportStatus(String status) {

        // null인 경우 빈 문자열로 변환하고 앞뒤 공백 제거
        String statusValue = status == null ? "" : status.trim();

        // 상태값이 없거나 ALL이면 전체 조회
        if (statusValue.isEmpty() || statusValue.equalsIgnoreCase("ALL")) {
            return null;
        }

        // 문자열을 ReportStatus Enum으로 변환
        try {
            return ReportStatus.valueOf(statusValue.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 사용자 ID 검증
    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
    }

    // 리소스 ID 검증
    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 신고 dto 값 검증
    private void validateReportFields(Long locationId, String title) {
        // 장소 ID 필수
        validateId(locationId);

        // 제목 필수 및 최대 200자
        if (title == null || title.isBlank() || title.length() > 200) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 신고 대상 검증: 본인 UNIT 또는 Member가 검증한 동일 단지의 신고 허용 활성 설비.
    private AssetClient.ReportAssetOption validateReportTarget(String bearer, Long organizationId, Long complexId,
            Long locationId, Long assetId, AuthorizationDecision decision) {
        validateId(organizationId);
        validateId(locationId);
        validateOptionalId(complexId);
        validateOptionalId(assetId);

        if ("HOUSEHOLD".equals(decision.accountType())) {
            if (!Boolean.TRUE.equals(decision.allowed())
                    || !decision.matchesResource(new com.fixops.workorder.common.security.dto.AuthorizationScope(
                            organizationId, complexId, locationId))) {
                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
            if (Objects.equals(decision.homeLocationId(), locationId)) {
                if (assetId != null) throw new BusinessException(ErrorCode.INVALID_INPUT);
                assetClient.findHouseholdUnit(bearer, organizationId, complexId, locationId);
                return null;
            }

            // Member가 동일 단지의 세대 외 활성 위치를 검증했고, Asset에서 설비-장소 연결을 재검증한다.
            if (assetId == null) throw new BusinessException(ErrorCode.INVALID_INPUT);
            return assetClient.requireReportAsset(bearer, organizationId, complexId,
                    decision.homeLocationId(), locationId, assetId);
        }

        // 기존 관리자/기술자/일반 PERSONAL 신고 정책은 변경하지 않는다.
        if (assetId != null) throw new BusinessException(ErrorCode.INVALID_INPUT);
        assetClient.findActiveLocation(bearer, organizationId, complexId, locationId);
        return null;
    }

    private void bindReportedAsset(Report report, AssetClient.ReportAssetOption asset) {
        if (asset == null) report.bindReportedAsset(null, null, null);
        else report.bindReportedAsset(asset.id(), asset.name(), asset.locationName());
    }

    // 조직·회원 검증
    private void validateMember(Long userId, Long organizationId, Long complexId) {
        // 사용자 ID 검증
        validateUserId(userId);

        // 조직 ID 검증
        validateId(organizationId);

        // 선택적 단지 ID 검증
        validateOptionalId(complexId);

    }


    // 선택적인 ID 검증
    private void validateOptionalId(Long id) {
        if (id != null && id <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 신고 생성 검증
    private void validateCreateReport(ReportSaveDTO dto, Long userId) {
        validateUserId(userId);

        if (dto == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 필수 조직 ID 검증
        validateId(dto.getOrganizationId());

        // 선택적 단지 ID 검증
        validateOptionalId(dto.getComplexId());

        validateReportFields(dto.getLocationId(), dto.getTitle());

        validateMember(userId, dto.getOrganizationId(), dto.getComplexId());

    }

    // 신고 수정 및 취소 가능 상태 검증
    private void validateEditableReportState(Report report) {

        // 작업지시가 연결된 신고는 수정 및 취소 불가
        if (report.getWorkOrderId() != null) {

            throw new BusinessException(
                    ErrorCode.INVALID_STATE_TRANSITION
            );
        }


        // REPORTED 상태에서만 가능
        if (report.getStatus() != ReportStatus.REPORTED) {

            throw new BusinessException(
                    ErrorCode.INVALID_STATE_TRANSITION
            );
        }
    }


    private Scope reportScope(Report report) {
        return new Scope(report.getOrganizationId(), report.getComplexId(), report.getLocationId());
    }

    // 신고 상세 표시용 회원 이름 조회
    private Map<Long, String> resolveReportMemberNames(Report report, String bearer, MemberNameContext context) {

        try {

            return memberAuthorizationClient.getMemberNames(
                    bearer,
                    report.getOrganizationId(),
                    report.getComplexId(),
                    report.getLocationId(),
                    context,
                    report.getReportedBy(),
                    report.getReviewedBy());

        } catch (BusinessException ex) {

            // 이름 조회 서비스 장애 시 기존 신고 상세 조회 유지
            if (ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE) {

                log.warn("신고 관련 회원 이름 조회 실패. reportId={}", report.getId());

                return Map.of();
            }


            // 인증·인가 및 입력값 오류는 기존 방식으로 처리
            throw ex;
        }
    }

    private boolean matchesScope(Report report, WorkOrder order) {

        return Objects.equals(report.getOrganizationId(), order.getOrganizationId()) && Objects.equals(
                report.getComplexId(), order.getComplexId()) && Objects.equals(report.getLocationId(),
                                                                               order.getLocationId());
    }
}
