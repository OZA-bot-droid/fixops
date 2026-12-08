package com.fixops.inventory.stock.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;

/**
 * 묶음 부품 사용 결과 (2026-12-07). usages 는 요청한 줄 순서 그대로, 줄마다 사용 기록 하나.
 * replayed: 같은 operationKey 로 이미 처리된 묶음인지. JSON 에는 넣지 않고 201/200 을 고르는 데만 쓴다.
 */
public record UsageBatchResult(
        long workOrderId,
        String operationKey,
        List<UsageResult> usages,
        @JsonIgnore boolean replayed) {}
