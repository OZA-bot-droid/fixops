package com.fixops.inventory.stock.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 묶음 부품 사용의 한 줄: 어떤 부품을 몇 개 (2026-12-07) */
public record UsageBatchItem(
        @NotNull @Positive Long partId,
        @NotNull @Min(1) @Max(100000) Integer quantity) {}
