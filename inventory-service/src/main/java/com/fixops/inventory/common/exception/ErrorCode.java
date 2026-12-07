package com.fixops.inventory.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 오류 코드 목록 (docs/04 4장 "오류 코드 매핑"이 기준).
 * 코드 이름, HTTP 상태, 화면에 보여줄 기본 메시지를 한 곳에 모아 둔다.
 * 코드를 새로 만들거나 바꿀 때는 docs/04 와 OpenAPI(ErrorEnvelope.code enum)도 함께 맞춘다.
 */
public enum ErrorCode {

    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    ORG_ACCESS_DENIED(HttpStatus.FORBIDDEN, "접근할 수 없습니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "재고가 부족합니다."),
    IDEMPOTENCY_KEY_REUSE(HttpStatus.CONFLICT, "같은 요청 키로 다른 내용을 보낼 수 없습니다."),

    // docs/04 에 아직 없는 코드. 같은 단지에 같은 SKU 가 이미 있음 (docs/04 추가 요청 필요)
    DUPLICATE_SKU(HttpStatus.CONFLICT, "이미 등록된 SKU입니다."),

    // docs/04 에 아직 없는 코드. 사용 중지(비활성) 부품에는 입고·사용·요청할 수 없음 (docs/04 추가 요청 필요)
    PART_INACTIVE(HttpStatus.CONFLICT, "사용 중지된 부품입니다. 입고·사용·요청할 수 없습니다."),

    // docs/04 에 아직 없는 코드. 배정(ASSIGNED)·진행 중(IN_PROGRESS)인 작업에만 부품을 쓸 수 있음 (D8, 2026-12-07 ASSIGNED 추가, docs/04 추가 요청 필요)
    // 이름은 계약(inventory.yaml·화면)에 이미 쓰고 있어서 그대로 두고 문구만 바꿨다
    WORK_ORDER_NOT_IN_PROGRESS(HttpStatus.CONFLICT, "배정되었거나 진행 중인 작업에만 부품을 사용할 수 있습니다."),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "이미 처리된 요청입니다."),
    // docs/04 에 아직 없는 코드. 사용한 수량보다 많이 반납하려 함 (D14, docs/04 추가 요청 필요)
    RETURN_QUANTITY_EXCEEDED(HttpStatus.CONFLICT, "사용한 수량보다 많이 반납할 수 없습니다."),   // 부품 요청 승인·반려 재시도 (docs/04 에 있는 코드)
    DEPENDENCY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 시도해 주세요."),

    // docs/04 에 없는 코드. 예상하지 못한 서버 오류용 (팀장 확인 필요)
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
