package com.fixops.inventory.stock.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 반납 요청 본문 (D14, POST /inventory/returns).
 *   {"usageId": 31, "quantity": 2, "operationKey": "return-31-a1b2c3", "reason": "작업 취소로 미사용"}
 *
 * usageId : 되돌릴 사용 기록. 그 사용을 기록한 본인만 반납을 확정할 수 있다
 * reason  : 선택 (조정과 달리 필수 아님)
 */
public record ReturnRequest(
        @NotNull @Positive Long usageId,
        @NotNull @Min(1) @Max(100000) Integer quantity,
        @NotBlank @Size(min = 8, max = 100) String operationKey,
        @Size(max = 200) String reason) {}
