package com.fixops.asset.asset.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 설비 등록 정보. 설비코드는 서버가 단지·분류 정보로 자동 생성한다. */
public record AssetCreateRequest(
        @NotNull @Positive Long organizationId,
        @Positive Long complexId,
        @NotNull @Positive Long locationId,
        @NotNull @Positive Long categoryId,
        @Size(max = 40) String siteCode,
        @jakarta.validation.constraints.NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description) {}
