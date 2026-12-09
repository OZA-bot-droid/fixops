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
    // 관리자 및 기술자 모두 직접 등록 및 신고 접수 가능
    public AuthorizationDecision requireCreate(String bearer, Long organizationId, Long complexId) {

        return authorizationService.requireStaff(bearer, organizationId, complexId);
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


    // Migrated create/read operations only. Legacy methods remain for booking and mutations.
    public AuthorizationDecision requireCreateOperation(String bearer,Long org,Long complex,boolean reportBased){
        return authorizationService.requireWorkOrderOperation(bearer,org,complex,
            reportBased?"WORKORDER_CREATE_FROM_REPORT":"WORKORDER_CREATE");
    }

    public AuthorizationDecision requireAdminRead(String bearer,Long org,Long complex){
        AuthorizationDecision decision=authorizationService.requireWorkOrderOperation(bearer,org,complex,"WORKORDER_ADMIN_READ");
        if(decision.role()!=MemberRole.ADMIN)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }

    public AuthorizationDecision requireReadOperation(String bearer,WorkOrder workOrder){
        AuthorizationDecision decision=authorizationService.requireWorkOrderOperation(bearer,
            workOrder.getOrganizationId(),workOrder.getComplexId(),"WORKORDER_READ");
        if(decision.role()!=MemberRole.ADMIN && (decision.role()!=MemberRole.TECHNICIAN
            || !Objects.equals(workOrder.getAssignedTo(),decision.memberId())))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }

    // 작업 상태 변경 권한
    public AuthorizationDecision requireStatusChange(String bearer, WorkOrder workOrder, WorkOrderStatus nextStatus) {

        if(nextStatus==null)throw new BusinessException(ErrorCode.INVALID_INPUT);
        String operation=switch(nextStatus){
            case IN_PROGRESS -> "WORKORDER_START";
            case COMPLETED -> "WORKORDER_COMPLETE";
            case CANCELLED, REJECTED -> "WORKORDER_ADMIN_STATUS";
            default -> throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        };
        AuthorizationDecision decision=authorizationService.requireWorkOrderOperation(bearer,
            workOrder.getOrganizationId(),workOrder.getComplexId(),operation);
        if(decision!=null && decision.role()==MemberRole.ADMIN)return decision;
        if(decision!=null && decision.role()==MemberRole.TECHNICIAN
            && (nextStatus==WorkOrderStatus.IN_PROGRESS||nextStatus==WorkOrderStatus.COMPLETED)
            && decision.memberId()!=null && Objects.equals(workOrder.getAssignedTo(),decision.memberId()))return decision;
        throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
    }

    public void requireAssignmentTarget(String bearer,WorkOrder workOrder,Long technicianId){
        authorizationService.requireAssignmentTarget(bearer,workOrder.getOrganizationId(),workOrder.getComplexId(),technicianId);
    }
    public AuthorizationDecision requireAssignmentOperation(String bearer,WorkOrder order,Long technicianId){
        var decision=authorizationService.requireAssignmentOperation(bearer,order.getOrganizationId(),order.getComplexId(),technicianId);
        if(decision==null||decision.role()!=MemberRole.ADMIN)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }
}
