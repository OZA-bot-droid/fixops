package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.dto.AssetCategoryResponse;
import com.fixops.asset.asset.dto.AssetCategoryCreateRequest;
import com.fixops.asset.asset.dto.AssetCategoryUpdateRequest;
import com.fixops.asset.asset.dto.AssetBulkCreateRequest;
import com.fixops.asset.asset.dto.AssetCreateRequest;
import com.fixops.asset.asset.dto.AssetResponse;
import com.fixops.asset.asset.dto.AssetUpdateRequest;
import com.fixops.asset.asset.dto.ReportAssetOptionResponse;
import com.fixops.asset.asset.service.AssetService;
import com.fixops.asset.common.security.AssetAuthorization;
import com.fixops.asset.common.enums.IndustryType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 설비 CRUD 및 조직별 카테고리 관리 HTTP API. */
@RestController
@RequestMapping("/api/assets")
@Validated
public class AssetController {
    private final AssetService assets;
    private final AssetAuthorization authorization;

    public AssetController(AssetService assets, AssetAuthorization authorization) {
        this.assets = assets;
        this.authorization = authorization;
    }

    @GetMapping
    public List<AssetResponse> list(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId) {
        authorization.requireAssetRead(bearer, organizationId, complexId);
        return assets.list(organizationId, complexId);
    }

    @GetMapping("/household-unit")
    public List<ReportAssetOptionResponse> householdUnit(
            @RequestHeader(value="Authorization",required=false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam @Positive Long complexId,
            @RequestParam @Positive Long locationId) {
        authorization.requireHouseholdUnitRead(bearer,organizationId,complexId,locationId);
        return assets.householdUnitAssets(organizationId,complexId,locationId);
    }

    /** 조직 USER와 현재 거주 중인 HOUSEHOLD에 단지의 활성 공용설비만 제공한다. */
    @GetMapping("/report-options")
    public List<ReportAssetOptionResponse> reportOptions(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam @Positive Long complexId) {
        var decision = authorization.requireReportOptionsRead(bearer, organizationId, complexId);
        authorization.requireIndustry(decision, IndustryType.BUILDING);
        return decision.household()
                ? assets.householdPublicReportOptions(organizationId, complexId)
                : assets.reportOptions(organizationId, complexId);
    }

    /** 로그인한 조직의 산업 유형별 설비 카테고리만 조회한다. */
    @GetMapping("/categories")
    public List<AssetCategoryResponse> categories(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId,
            @RequestParam IndustryType industryType) {
        // 공동주택은 Member가 단지 관리 범위까지 확인하므로 선택된 complexId를 전달한다.
        var decision = authorization.requireAssetRead(bearer, organizationId, complexId);
        authorization.requireIndustry(decision, industryType);
        return assets.categories(organizationId, industryType);
    }

    /** 조직 USER와 현재 거주 중인 HOUSEHOLD에 공동주택 수리 유형 여섯 가지만 제공한다. */
    @GetMapping("/report-categories")
    public List<AssetCategoryResponse> reportCategories(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam @Positive Long complexId) {
        var decision = authorization.requireReportCategoriesRead(bearer, organizationId, complexId);
        authorization.requireIndustry(decision, IndustryType.BUILDING);
        return assets.reportCategories(organizationId);
    }

    /** 신고 화면에서 공용시설 5종을 관리·기술·사용자 및 거주 세대 계정에 제공한다. */
    @GetMapping("/public-facility-categories")
    public List<AssetCategoryResponse> publicFacilityCategories(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @RequestParam @Positive Long organizationId,
            @RequestParam @Positive Long complexId) {
        var decision = authorization.requirePublicFacilityCategoriesRead(bearer, organizationId, complexId);
        authorization.requireIndustry(decision, IndustryType.BUILDING);
        return assets.publicFacilityCategories(organizationId);
    }

    /** 조직 관리자가 해당 조직에 새 설비 카테고리를 등록한다. */
    @PostMapping("/categories")
    public ResponseEntity<AssetCategoryResponse> createCategory(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @Valid @RequestBody AssetCategoryCreateRequest request) {
        var decision = authorization.requireOrganizationWrite(bearer, request.organizationId());
        authorization.requireIndustry(decision, request.industryType());
        AssetCategoryResponse created = assets.createCategory(request);
        return ResponseEntity.created(URI.create("/api/assets/categories/" + created.id())).body(created);
    }

    /** 카테고리의 산업 유형은 유지하고 이름만 수정한다. */
    @PatchMapping("/categories/{id}")
    public AssetCategoryResponse updateCategory(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @PathVariable @Positive Long id,
            @RequestParam @Positive Long organizationId,
            @Valid @RequestBody AssetCategoryUpdateRequest request) {
        authorization.requireOrganizationWrite(bearer, organizationId);
        return assets.updateCategory(id, organizationId, request);
    }

    /** 설비가 참조 중이지 않은 조직 카테고리만 삭제한다. */
    @DeleteMapping("/categories/{id}")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCategory(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @PathVariable @Positive Long id,
            @RequestParam @Positive Long organizationId) {
        authorization.requireOrganizationWrite(bearer, organizationId);
        assets.deleteCategory(id, organizationId);
    }

    @PostMapping
    public ResponseEntity<AssetResponse> create(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @Valid @RequestBody AssetCreateRequest request) {
        var decision = authorization.requireAssetWrite(bearer, request.organizationId(), request.complexId());
        AssetResponse created = assets.create(request, authorization.organizationIndustry(decision));
        return ResponseEntity.created(URI.create("/api/assets/" + created.id())).body(created);
    }

    /** 하나의 카테고리·설비명을 여러 설치 위치에 같은 요청으로 등록한다. */
    @PostMapping("/bulk")
    public ResponseEntity<List<AssetResponse>> createBulk(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @Valid @RequestBody AssetBulkCreateRequest request) {
        var decision = authorization.requireAssetWrite(bearer, request.organizationId(), request.complexId());
        List<AssetResponse> created = assets.createBulk(request, authorization.organizationIndustry(decision));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/{id}")
    public AssetResponse update(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @PathVariable @Positive Long id,
            @RequestParam @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId,
            @Valid @RequestBody AssetUpdateRequest request) {
        authorization.requireAssetWrite(bearer, organizationId, complexId);
        return assets.update(id, organizationId, complexId, request);
    }
}
