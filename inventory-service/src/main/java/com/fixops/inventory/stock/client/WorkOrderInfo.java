package com.fixops.inventory.stock.client;

/**
 * WorkOrder 서비스에서 받아 오는 작업 정보 중, 부품 사용 확인에 필요한 것만.
 *
 * organizationId       : 작업이 속한 단지. 요청한 사람의 단지와 같아야 한다 (다르면 404)
 * status               : REPORTED / ASSIGNED / IN_PROGRESS / COMPLETED / REJECTED / CANCELLED (docs/04)
 *                        ASSIGNED(배정됨)·IN_PROGRESS(진행 중) 일 때 부품을 쓸 수 있다
 *                        (D8 은 IN_PROGRESS 만이었으나 2026-12-07 에 ASSIGNED 추가: 출발 전 창고에서 미리 챙겨 가는 경우.
 *                         REPORTED 는 담당 기사가 없어서 계속 막는다)
 * assignedTechnicianId : 배정된 기사. TECHNICIAN 은 자기에게 배정된 작업에만 부품을 쓸 수 있다 (없으면 null)
 *
 * WorkOrder 응답에서는 배정 기사가 assignedTo 라는 이름으로 온다.
 * HttpWorkOrderClient 가 받아서 assignedTechnicianId 로 바꿔 담는다 (D11). 우리 쪽 이름은 그대로 둔다.
 */
public record WorkOrderInfo(
        long workOrderId,
        long organizationId,
        String status,
        Long assignedTechnicianId) {

    /** 부품을 쓸 수 있는 상태인가: 배정됨(ASSIGNED) 또는 진행 중(IN_PROGRESS) */
    public boolean canUseParts() {
        return "ASSIGNED".equals(status) || "IN_PROGRESS".equals(status);
    }
}
