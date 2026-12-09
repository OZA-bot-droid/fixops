package com.fixops.inventory.stock.client;

/** Verified request context and original user bearer for the internal WorkOrder check. */
public record WorkOrderCaller(String authorization, Long complexId) {}
