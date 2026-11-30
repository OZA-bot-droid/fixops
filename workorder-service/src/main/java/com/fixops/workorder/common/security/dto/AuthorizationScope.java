package com.fixops.workorder.common.security.dto;

// Member 내부 권한 검증 API에 전달할 요청 DTO
public record AuthorizationScope(Long organizationId, Long complexId, Long locationId) {
}