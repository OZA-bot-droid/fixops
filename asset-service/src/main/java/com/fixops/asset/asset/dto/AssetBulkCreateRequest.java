package com.fixops.asset.asset.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 같은 설비명·카테고리로 여러 설치 위치에 설비를 한 번에 등록한다. */
public record AssetBulkCreateRequest(
        @NotNull @Positive Long organizationId,
        @Positive Long complexId,
        @NotNull @Positive Long categoryId,
        @NotEmpty List<@NotNull @Positive Long> locationIds,
        @Size(max = 40) String siteCode,
        @NotBlank @Size(max = 20) String name,
        @Size(max = 30) String description) {}
