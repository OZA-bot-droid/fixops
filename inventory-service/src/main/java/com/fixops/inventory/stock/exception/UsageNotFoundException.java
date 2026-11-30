package com.fixops.inventory.stock.exception;

// 반납할 사용 기록이 없거나 다른 조직 것 (RESOURCE_NOT_FOUND, 404)
public class UsageNotFoundException extends RuntimeException {
    public UsageNotFoundException(long usageId) {
        super("usage not found: " + usageId);
    }
}
