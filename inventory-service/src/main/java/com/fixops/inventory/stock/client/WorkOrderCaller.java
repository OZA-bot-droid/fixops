package com.fixops.inventory.stock.client;

/**
 * WorkOrder 에 "누가 묻는지"를 함께 전하기 위한 값 (D11).
 *
 * authorization : 사용자가 보낸 "Bearer eyJ..." 그대로 (없으면 null). WorkOrder 가 이 JWT 로 사용자를 확인한다.
 *
 * 예전에는 memberId 도 X-Member-Id 헤더로 같이 보냈다. 2026-12-02 병합된 WorkOrder 가 JWT 만 받고,
 * X-Member-Id 는 누구나 적어 보낼 수 있는 위조 가능 헤더라 (D13) 2026-12-03 에 뺐다.
 */
public record WorkOrderCaller(String authorization) {}
