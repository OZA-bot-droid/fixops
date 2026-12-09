package com.fixops.workorder.common.security.service;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.domain.MemberRole;

import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.dto.AuthorizationScope;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.Set;

@Service
@RequiredArgsConstructor
public class MemberAuthorizationService {

    private final MemberAuthorizationClient authorizationClient;


    // 공통 권한 검증
    public AuthorizationDecision require(String bearer, Long organizationId, Long complexId, Long locationId, Set<MemberRole> allowedRoles) {

        AuthorizationScope scope = new AuthorizationScope(organizationId, complexId, locationId);

        AuthorizationDecision decision = authorizationClient.check(bearer, scope);

        // 허용된 조직 역할인지 확인
        if (decision == null || !Boolean.TRUE.equals(decision.allowed()) || !decision.matchesResource(scope)
                || allowedRoles == null || !allowedRoles.contains(decision.role())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        return decision;
    }


    // 관리자 권한
    public AuthorizationDecision requireAdmin(String bearer, Long organizationId, Long complexId) {

        return require(bearer, organizationId, complexId, null, Set.of(MemberRole.ADMIN));
    }


    // 기술자 권한
    public AuthorizationDecision requireTechnician(String bearer, Long organizationId, Long complexId) {

        return require(bearer, organizationId, complexId, null, Set.of(MemberRole.TECHNICIAN));
    }


    // 관리자 및 기술자 권한
    public AuthorizationDecision requireStaff(String bearer, Long organizationId, Long complexId) {

        return require(bearer, organizationId, complexId, null, Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN));
    }


    // 일반 사용자 권한
    public AuthorizationDecision requireUser(String bearer, Long organizationId, Long complexId, Long locationId) {

        return require(bearer, organizationId, complexId, locationId, Set.of(MemberRole.USER));
    }


    // 모든 조직 역할 허용
    public AuthorizationDecision requireMember(String bearer, Long organizationId, Long complexId, Long locationId) {

        return require(bearer, organizationId, complexId, locationId, Set.of(MemberRole.ADMIN, MemberRole.TECHNICIAN, MemberRole.USER));
    }

    public AuthorizationDecision requireReportOperation(String bearer,Long org,Long complex,String operation){
        return authorizationClient.checkReportOperation(bearer,org,complex,operation);
    }

    public AuthorizationDecision requireWorkOrderOperation(String bearer,Long org,Long complex,String operation){
        return authorizationClient.checkWorkOrderOperation(bearer,org,complex,operation);
    }

    public void requireAssignmentTarget(String bearer,Long organizationId,Long complexId,Long technicianId){
        authorizationClient.requireAssignmentTarget(bearer,organizationId,complexId,technicianId);
    }
    public AuthorizationDecision requireAssignmentOperation(String bearer,Long org,Long complex,Long technicianId){
        return authorizationClient.checkAssignmentOperation(bearer,org,complex,technicianId);
    }

    public AuthorizationDecision requireBookingOperation(String bearer,Long org,Long complex,Long location,String operation,Set<MemberRole> roles){
        var decision=authorizationClient.checkBookingOperation(bearer,org,complex,location,operation);
        if(decision==null||!Boolean.TRUE.equals(decision.allowed())||roles==null||!roles.contains(decision.role())
            ||!decision.matchesResource(new AuthorizationScope(org,complex,location))
            ||!java.util.Objects.equals(complex,decision.complexId())
            ||!java.util.Objects.equals(location,decision.locationId()))throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }

}
