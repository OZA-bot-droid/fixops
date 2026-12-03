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

        Report report = reportSaveDTO.toEntity(userId);

        Report saved = reportRepository.save(report);

        return ReportResponseDTO.fromEntity(saved);
    }

    // 유저 신고 조회
    @Transactional(readOnly = true)
    public Page<ReportResponseDTO> getMyReport(String bearer, Long organizationId, Long complexId, Long locationId, String title,
                                    String status, int page, int size) {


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

        // 8. 조건 없음 - 전체 조회
        return toReadPage(
                reportRepository.findMyReportsInScope(userId, organizationId, complexId, locationId, reportStatus,
                                                      keyword, pageable));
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

        // 5. 장소 소속 검증
        validateReportLocation(report.getOrganizationId(), report.getComplexId(), dto.getLocationId(), userId);

        // 6. 신고 수정
        report.updateReport(dto.getLocationId(), dto.getTitle(), dto.getDescription());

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
    @Transactional(readOnly = true)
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
                                                          keyword, pageable));
        }


        // 관리자: 기존 상태 필터 유지
        ReportStatus reportStatus = parseReportStatus(status);


        return toReadPage(
                reportRepository.findAdminReports(organizationId, complexId, locationId, reportStatus, keyword,
                                                  pageable));
    }

    // 신고 상세 조회
    @Transactional(readOnly = true)
    public ReportResponseDTO getMyReportDetail(Long reportId, String bearer) {
        validateId(reportId);

        // 1. Report 조회
        Report report = reportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 2. Member 인증·인가 및 신고 소유권 검증
        reportAuthorization.requireOwner(bearer, report);


        return toReadDTO(report);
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


        // 신고 조회
        Report report = reportRepository.findById(reportId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 관리자 또는 접수 가능한 신고를 조회하는 기술자
        reportAuthorization.requireStaffRead(bearer, report);


        return toReadDTO(report);
    }

    // 신고 단건 조회용 메서드
    private ReportResponseDTO toReadDTO(Report report) {

        String workOrderTitle = null;

        if (report.getWorkOrderId() != null) {

            workOrderTitle = workOrderRepository.findById(report.getWorkOrderId()).filter(
                    order -> matchesScope(report, order)).map(WorkOrder::getTitle).orElse(null);
        }

        return ReportResponseDTO.fromEntity(report, workOrderTitle);
    }

    // 신고 목록 조회용 메서드 - 신고 목록에서 각 작업지시를 개별 조회하면 N+1 문제가 발생할 수 있으므로 일괄 조회
    private Page<ReportResponseDTO> toReadPage(Page<Report> reports) {

        var workOrderIds = reports.getContent().stream().map(Report::getWorkOrderId).filter(
                Objects::nonNull).distinct().toList();

        Map<Long, WorkOrder> orders = workOrderRepository.findAllById(workOrderIds).stream().collect(
                Collectors.toMap(WorkOrder::getId, order -> order));

        return reports.map(report -> {

            WorkOrder order = orders.get(report.getWorkOrderId());

            String title = order != null && matchesScope(report, order) ? order.getTitle() : null;

            return ReportResponseDTO.fromEntity(report, title);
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

    // 신고 장소 검증
    private void validateReportLocation(Long organizationId, Long complexId, Long locationId, Long userId) {

        // 필수 ID 검증
        validateId(organizationId);
        validateId(locationId);

        // 선택적 단지 ID 검증
        validateOptionalId(complexId);

        // TODO: Asset / Member 서비스 연동 후 추가
        // - locationId가 실제 존재하는지
        // - 해당 장소가 organizationId에 속하는지
        // - complexId가 존재한다면 해당 단지에 속하는지
        // - 조직 유형에 따른 단지 ID 필수 여부 검증
        // - 현재 활성화된 장소인지
        // - userId에게 신고 권한이 있는지
    }

    // TODO: Member 서비스 연동 후 구현
    // 조직·회원 검증
    private void validateMember(Long userId, Long organizationId, Long complexId) {
        // 사용자 ID 검증
        validateUserId(userId);

        // 조직 ID 검증
        validateId(organizationId);

        // 선택적 단지 ID 검증
        validateOptionalId(complexId);

        // 1. 인증된 사용자 확인
        // 2. 조직 소속 및 역할 검증
        // 3. 단지 접근 권한 검증
        // 4. 신고 가능한 세대 또는 공용 공간인지 검증
        // 5. 신고 가능한 장소인지 검증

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

        validateReportLocation(dto.getOrganizationId(), dto.getComplexId(), dto.getLocationId(), userId);

        // TODO: 인증된 사용자 조직/세대 권한 검증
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

    private boolean matchesScope(Report report, WorkOrder order) {

        return Objects.equals(report.getOrganizationId(), order.getOrganizationId()) && Objects.equals(
                report.getComplexId(), order.getComplexId()) && Objects.equals(report.getLocationId(),
                                                                               order.getLocationId());
    }
}
