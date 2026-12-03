package com.fixops.workorder.workorder.policy;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;

import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
@RequiredArgsConstructor
public class WorkOrderAuthorization {

    private final MemberAuthorizationService authorizationService;


    // 관리자 권한
    public AuthorizationDecision requireAdmin(String bearer, Long organizationId, Long complexId) {

        return authorizationService.requireAdmin(bearer, organizationId, complexId);
    }


    // 기존 작업지시 기준 관리자 권한
    public AuthorizationDecision requireAdmin(String bearer, WorkOrder workOrder) {

        return requireAdmin(bearer, workOrder.getOrganizationId(), workOrder.getComplexId());
    }


    // 기술자 본인 작업 목록 접근 권한
    public AuthorizationDecision requireTechnician(String bearer, Long organizationId, Long complexId) {

        return authorizationService.requireTechnician(bearer, organizationId, complexId);
    }

    // 작업지시 생성 권한
    public AuthorizationDecision requireCreate(String bearer, Long organizationId, Long complexId, Long reportId) {

        // 신고 기반 작업지시:
        // 관리자 또는 기술자 생성 가능
        if (reportId != null) {

            return authorizationService.requireStaff(bearer, organizationId, complexId);
        }


        // 일반 작업지시:
        // 관리자만 생성 가능
        return authorizationService.requireAdmin(bearer, organizationId, complexId);
    }


    // 작업지시 조회 권한
    public AuthorizationDecision requireRead(String bearer, WorkOrder workOrder) {

        AuthorizationDecision decision = authorizationService.requireStaff(bearer, workOrder.getOrganizationId(), workOrder.getComplexId());

        // 기술자는 본인에게 배정된 작업만 조회 가능
        if (decision.role() == MemberRole.TECHNICIAN && !Objects.equals(workOrder.getAssignedTo(), decision.memberId())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        return decision;
    }


    // 작업 상태 변경 권한
    public AuthorizationDecision requireStatusChange(String bearer, WorkOrder workOrder, WorkOrderStatus nextStatus) {

        AuthorizationDecision decision = requireRead(bearer, workOrder);


        if (decision.role() == MemberRole.ADMIN) {

            return decision;
        }


        if (decision.role() == MemberRole.TECHNICIAN && (nextStatus == WorkOrderStatus.IN_PROGRESS || nextStatus == WorkOrderStatus.COMPLETED)) {

            return decision;
        }


        throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
    }
}