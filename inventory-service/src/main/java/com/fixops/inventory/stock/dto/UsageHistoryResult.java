package com.fixops.inventory.stock.dto;

import java.time.Instant;

/**
 * 작업별 부품 사용 내역 한 줄 (D12, GET /inventory/usages).
 *
 * status : ACTIVE(사용됨) / CANCELLED(취소됨, 반납 기능이 생기면 쓰인다)
 * returnedQuantity : 이 사용에서 반납한 합계 (D14). 실제 사용량 = quantity - returnedQuantity
 * usedBy : 사용한 회원 번호. part_usage 에는 없어서 같은 멱등 키의 원장(stock_movement.created_by)에서 가져온다
 * usedByName : 사용한 회원 이름 (2026-12-15). 이름은 Member 소유라 응답 직전에 Member 에 물어 채운다.
 *              못 받으면 null (화면은 "회원 #번호" 로 보여 준다)
 */
public record UsageHistoryResult(
        long usageId,
        long workOrderId,
        long partId,
        String sku,
        String partName,
        int quantity,
        String status,
        Long usedBy,
        Instant occurredAt,
        int returnedQuantity,
        String usedByName) {

    /** 이름만 채운 새 줄 (record 는 값을 바꿀 수 없어서 새로 만든다) */
    public UsageHistoryResult withUsedByName(String name) {
        return new UsageHistoryResult(usageId, workOrderId, partId, sku, partName, quantity, status,
                usedBy, occurredAt, returnedQuantity, name);
    }
}
