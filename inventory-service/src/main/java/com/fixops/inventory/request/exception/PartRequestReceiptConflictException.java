package com.fixops.inventory.request.exception;

/**
 * 부품 요청으로 입고를 등록할 수 없을 때 (INVALID_STATE_TRANSITION, 409, 2026-12-03).
 *   - 이미 그 요청으로 입고했음
 *   - 승인되지 않은 요청이거나, 다시 사용 요청(REACTIVATE)
 *   - 요청한 부품과 다른 부품으로 입고하려 함
 * 입고와 같은 트랜잭션에서 확인하므로, 이 예외가 나면 입고도 되지 않는다.
 */
public class PartRequestReceiptConflictException extends RuntimeException {
    public PartRequestReceiptConflictException(long requestId) {
        super("이 부품 요청으로는 입고할 수 없습니다. 이미 입고했거나, 승인되지 않았거나, 요청한 부품과 다릅니다. (요청 #" + requestId + ")");
    }
}
