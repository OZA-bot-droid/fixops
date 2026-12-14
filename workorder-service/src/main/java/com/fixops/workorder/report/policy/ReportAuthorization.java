package com.fixops.workorder.report.policy;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;

import com.fixops.workorder.report.domain.Report;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Objects;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.report.domain.ReportStatus;


@Component
@RequiredArgsConstructor
public class ReportAuthorization {

    private final MemberAuthorizationService authorizationService;


    // 신고 등록 권한
    public AuthorizationDecision requireCreate(String bearer, Long organizationId, Long complexId, Long locationId) {

        return authorizationService.requireMember(bearer, organizationId, complexId, locationId);
    }


    // 관리자 신고 목록 접근 권한
    public AuthorizationDecision requireAdmin(String bearer, Long organizationId, Long complexId) {

        return authorizationService.requireReportOperation(bearer, organizationId, complexId, "REPORT_MANAGE");
    }


    // 관리자 신고 상세 접근 권한
    public AuthorizationDecision requireAdmin(String bearer, Report report) {

        return requireAdmin(bearer, report.getOrganizationId(), report.getComplexId());
    }

    // 관리자 및 기술자 신고 목록 조회 권한
    public AuthorizationDecision requireStaffRead(String bearer, Long organizationId, Long complexId) {

        return authorizationService.requireReportOperation(bearer, organizationId, complexId, "REPORT_READ");
    }


    // 관리자 및 기술자 신고 상세 조회 권한
    public AuthorizationDecision requireStaffRead(String bearer, Report report) {

        AuthorizationDecision decision = requireStaffRead(bearer, report.getOrganizationId(), report.getComplexId());

        // 기술자는 아직 접수되지 않은 신고만 조회 가능
        if (decision.role() == MemberRole.TECHNICIAN) {

            if (report.getStatus() != ReportStatus.REPORTED || report.getWorkOrderId() != null) {

                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
            }
        }

        return decision;
    }

    // 본인 신고 접근 권한
    public AuthorizationDecision requireOwner(String bearer, Report report) {

        AuthorizationDecision decision = requireCreate(bearer, report.getOrganizationId(), report.getComplexId(), report.getLocationId());

        if (!Objects.equals(report.getReportedBy(), decision.memberId()) || !decision.ownsOccupancy(report.getReporterOccupancyVersion()) || !Objects.equals(report.getReporterHomeLocationId(),decision.homeLocationId())) {

            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }

        return decision;
    }


    // 신고 수정 권한
    public AuthorizationDecision requireUpdate(String bearer, Report report, Long newLocationId) {

        AuthorizationDecision owner = requireOwner(bearer, report);

        if (!Objects.equals(report.getLocationId(), newLocationId)) {

            AuthorizationDecision target = requireCreate(bearer, report.getOrganizationId(), report.getComplexId(), newLocationId);

            if (!Objects.equals(owner.memberId(), target.memberId()) || !Objects.equals(owner.occupancyVersion(), target.occupancyVersion()) || !Objects.equals(owner.homeLocationId(),target.homeLocationId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
            return target;
        }

        return owner;
    }
}