package com.fixops.workorder.common.security.dto;

import com.fixops.workorder.common.security.domain.MemberRole;

// Member에서 반환하는 실제 응답 필드
public record AuthorizationDecision(Long memberId, Long membershipId,
                                    Long organizationId,
                                    MemberRole role,
                                    Boolean allowed, String accountType, Long occupancyVersion,
                                    Long complexId, Long locationId, Long homeLocationId) {
    public AuthorizationDecision(Long memberId,Long membershipId,Long organizationId,MemberRole role,Boolean allowed,String accountType,Long occupancyVersion,Long complexId,Long locationId){
        this(memberId,membershipId,organizationId,role,allowed,accountType,occupancyVersion,complexId,locationId,null);
    }
    public AuthorizationDecision(Long memberId, Long membershipId, Long organizationId, MemberRole role, Boolean allowed, String accountType, Long occupancyVersion) {
        this(memberId,membershipId,organizationId,role,allowed,accountType,occupancyVersion,null,null,null);
    }
    public boolean matchesResource(AuthorizationScope scope) {
        if(scope==null || !validOccupancy() || !java.util.Objects.equals(organizationId,scope.organizationId())) return false;
        if(!"HOUSEHOLD".equals(accountType)) return true;
        return complexId!=null && complexId>0 && locationId!=null && locationId>0
            && java.util.Objects.equals(complexId,scope.complexId()) && java.util.Objects.equals(locationId,scope.locationId());
    }
    public AuthorizationDecision(Long memberId, Long membershipId, Long organizationId, MemberRole role, Boolean allowed) {
        this(memberId,membershipId,organizationId,role,allowed,"PERSONAL",null);
    }
    public boolean validOccupancy() {
        if ("HOUSEHOLD".equals(accountType)) return role == MemberRole.USER && occupancyVersion != null && occupancyVersion > 0 && homeLocationId != null && homeLocationId > 0;
        return (accountType == null || "PERSONAL".equals(accountType)) && occupancyVersion == null && homeLocationId == null;
    }
    public boolean ownsOccupancy(Long storedVersion) {
        return validOccupancy() && java.util.Objects.equals(occupancyVersion, storedVersion);
    }
}