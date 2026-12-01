package com.fixops.inventory.stock.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 재고 조정 요청 본문 (D14, POST /inventory/adjustments, ADMIN).
 *   {"partId": 92, "quantityDelta": -2, "operationKey": "adjust-92-a1b2c3", "reason": "실사 결과 2개 부족"}
 *
 * quantityDelta : 늘리면 +, 줄이면 -. 0 은 안 됨 (Service 에서 확인)
 * reason        : 필수 (왜 장부와 실제가 달랐는지가 남아야 나중에 추적할 수 있다)
 */
public record AdjustmentRequest(
        @NotNull @Positive Long partId,
        @NotNull @Min(-100000) @Max(100000) Integer quantityDelta,
        @NotBlank @Size(min = 8, max = 100) String operationKey,
        @NotBlank @Size(max = 200) String reason) {}
