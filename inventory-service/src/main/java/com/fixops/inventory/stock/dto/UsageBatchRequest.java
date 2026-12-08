package com.fixops.inventory.stock.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 묶음 부품 사용 요청 본문 (POST /api/inventory/usages/batch, 2026-12-07).
 *   {"workOrderId": 811, "operationKey": "usage-batch-1a2b3c",
 *    "items": [{"partId": 92, "quantity": 2}, {"partId": 7, "quantity": 1}]}
 *
 * 한 작업에서 쓴 부품 여러 개를 한 번에 기록한다. 전부 성공하거나 전부 실패한다 (한 트랜잭션).
 * operationKey 는 묶음 전체의 멱등 키. Idempotency-Key 헤더와 같아야 한다.
 *   각 줄의 사용 기록·원장에는 "operationKey:partId" 를 키로 저장한다 (그래서 80자까지만 받는다:
 *   80 + ":" + 부품 번호 19자리 = 100, DB operation_key 칸 크기).
 * 같은 부품을 두 줄에 넣으면 400 (화면이 한 줄로 합쳐 보낸다).
 */
public record UsageBatchRequest(
        @NotNull @Positive Long workOrderId,
        @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull UsageBatchItem> items,
        @NotBlank @Size(min = 8, max = 80) String operationKey) {}
