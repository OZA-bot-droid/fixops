package com.fixops.inventory.request.dto;

import java.time.Instant;
import java.util.List;

/**
 * 부품 요청 한 건.
 * requestType : STOCK(부품을 사 달라) / REACTIVATE(사용 중지된 부품을 다시 쓰게 해 달라, 2026-12-02)
 * status : REQUESTED(요청됨) / APPROVED(승인) / REJECTED(반려)
 * 승인은 기록만 한다. 재고는 관리자가 입고(POST /inventory/receipts)로 따로 늘린다 (2026-11-27 결정).
 * receivedAt: 이 요청으로 입고를 등록한 시각 (없으면 아직 입고 전, 2026-12-03)
 * receivedQuantity: 이 요청으로 실제 입고한 수량 (2026-12-07). 요청 수량(quantity)과 다를 수 있다
 *                   (거래처가 일부만 보냄, 박스 단위 등). 연결된 원장(received_movement_id)의 수량. 입고 전이면 null
 * images: 첨부 사진 정보 (최대 1장, 요청할 때만 첨부). 사진 내용은 따로 받는다
 */
public record PartRequestResult(
        long requestId,
        String requestType,
        Long partId,
        String partName,
        String sku,
        String category,
        String unit,
        Integer safetyStock,
        int quantity,
        Long workOrderId,
        String reason,
        String status,
        String rejectReason,
        long requestedBy,
        Long decidedBy,
        Instant requestedAt,
        Instant decidedAt,
        Instant receivedAt,
        Integer receivedQuantity,
        List<PartRequestImageInfo> images) {

    /** 사진 정보를 채운 새 결과 (record 는 값을 바꿀 수 없어서 새로 만든다) */
    public PartRequestResult withImages(List<PartRequestImageInfo> newImages) {
        return new PartRequestResult(requestId, requestType, partId, partName, sku, category, unit, safetyStock, quantity,
                workOrderId, reason, status, rejectReason, requestedBy, decidedBy, requestedAt, decidedAt, receivedAt, receivedQuantity,
                newImages);
    }
}
