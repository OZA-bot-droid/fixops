package com.fixops.workorder.common.security.dto;

// 검증 response dto
public record AuthorizationResponse(Boolean success, AuthorizationDecision data) {
}