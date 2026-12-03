package com.fixops.inventory.request.exception;

/**
 * 다시 사용 요청을 받을 수 없는 상태일 때 (INVALID_STATE_TRANSITION, 409, 2026-12-02).
 *   - 이미 사용 중(ACTIVE)인 부품
 *   - 같은 부품에 처리 전 다시 사용 요청이 이미 있음 (DB 부분 유일 색인이 막는다)
 * 이유가 둘이라 화면에 보여 줄 문장을 메시지로 담는다.
 */
public class PartReactivationConflictException extends RuntimeException {
    public PartReactivationConflictException(String message) {
        super(message);
    }
}
