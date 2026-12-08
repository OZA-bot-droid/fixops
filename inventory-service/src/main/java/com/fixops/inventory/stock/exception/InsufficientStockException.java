package com.fixops.inventory.stock.exception;

// 재고부족 (INSUFFICIENT_STOCK, 409)
// partId 가 있으면 오류 응답 details 에 넣는다: 묶음 사용에서 어느 부품이 모자란지 화면이 알 수 있게 (2026-12-07)
public class InsufficientStockException extends RuntimeException {
    private final Long partId;

    public InsufficientStockException(String message) {
        this(message, null);
    }

    public InsufficientStockException(String message, Long partId) {
        super(message);
        this.partId = partId;
    }

    public Long getPartId() {
        return partId;
    }
}
