package com.fixops.inventory.stock.exception;

// 사용한 수량보다 많이 반납하려 함 (RETURN_QUANTITY_EXCEEDED, 409)
public class ReturnExceedsUsageException extends RuntimeException {
    public ReturnExceedsUsageException(long usageId, int used, int returned, int requested) {
        super("return exceeds usage: usageId=" + usageId + ", used=" + used + ", returned=" + returned + ", requested=" + requested);
    }
}
