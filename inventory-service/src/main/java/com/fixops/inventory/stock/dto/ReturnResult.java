package com.fixops.inventory.stock.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;

/**
 * 반납 결과 (D14).
 *   returnedTotal     : 이 사용 기록에서 지금까지 반납한 합계 (이번 포함)
 *   remainingQuantity : 반납 후 부품 재고
 *   replayed          : 같은 키 재시도였는지. JSON 에는 넣지 않고 Controller 가 200/201 을 고르는 데만 쓴다
 */
public record ReturnResult(
        long movementId,
        long usageId,
        long workOrderId,
        long partId,
        int quantity,
        int returnedTotal,
        int remainingQuantity,
        Instant occurredAt,
        @JsonIgnore boolean replayed) {}
