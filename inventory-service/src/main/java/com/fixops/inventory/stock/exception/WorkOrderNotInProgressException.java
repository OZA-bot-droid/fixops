package com.fixops.inventory.stock.exception;

/**
 * 작업이 배정(ASSIGNED)·진행 중(IN_PROGRESS)이 아니라 부품을 쓸 수 없을 때 (WORK_ORDER_NOT_IN_PROGRESS, 409).
 * 클래스·코드 이름은 계약 유지를 위해 그대로 둔다 (2026-12-07 ASSIGNED 추가).
 * 예) 아직 배정만 된 작업(ASSIGNED), 이미 끝난 작업(COMPLETED), 취소된 작업(CANCELLED).
 */
public class WorkOrderNotInProgressException extends RuntimeException {
    public WorkOrderNotInProgressException(long workOrderId, String status) {
        super("부품을 쓸 수 없는 작업 상태입니다: workOrderId=" + workOrderId + ", status=" + status);
    }
}
