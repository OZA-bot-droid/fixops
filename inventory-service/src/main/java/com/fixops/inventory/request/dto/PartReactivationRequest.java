package com.fixops.inventory.request.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 다시 사용 요청 본문 (TECHNICIAN → ADMIN, 2026-12-02).
 *   partId : 사용 중지(INACTIVE)된 부품
 *   reason : 왜 다시 써야 하는지 (선택)
 * 관리자가 승인하면 부품이 다시 사용 중(ACTIVE)이 된다. 반려하면 그대로 중지 상태.
 */
public record PartReactivationRequest(
        @NotNull @Positive Long partId,
        @Size(max = 500) String reason) {}
