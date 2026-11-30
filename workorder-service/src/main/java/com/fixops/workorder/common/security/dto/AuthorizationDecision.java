package com.fixops.workorder.common.security.dto;

import com.fixops.workorder.common.security.domain.MemberRole;

// Member에서 반환하는 실제 응답 필드
public record AuthorizationDecision(Long memberId, Long membershipId,
                                    Long organizationId,
                                    MemberRole role,
                                    Boolean allowed) {
}