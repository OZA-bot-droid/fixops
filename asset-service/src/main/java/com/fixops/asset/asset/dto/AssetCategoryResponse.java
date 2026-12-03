package com.fixops.asset.asset.dto;

import com.fixops.asset.asset.entity.AssetCategory;
import com.fixops.asset.common.enums.IndustryType;

/** 산업별 설비 분류와 관리번호 약어 응답. */
public record AssetCategoryResponse(Long id, Long organizationId, IndustryType industryType, String name, String code) {
    public static AssetCategoryResponse from(AssetCategory category) {
        return new AssetCategoryResponse(category.getId(), category.getOrganizationId(),
                category.getIndustryType(), category.getName(), category.getCode());
    }
}
