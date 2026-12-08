package com.fixops.asset.asset.dto;

import com.fixops.asset.asset.entity.Asset;

/** USER 신고 화면에서 공용설비를 선택할 때 필요한 최소 정보만 반환한다. */
public record ReportAssetOptionResponse(
        Long id,
        String name,
        String categoryName,
        Long locationId,
        String locationName) {

    public static ReportAssetOptionResponse from(Asset asset) {
        return new ReportAssetOptionResponse(
                asset.getId(), asset.getName(), asset.getCategoryName(),
                asset.getLocationId(), asset.getLocation().getName());
    }
}
