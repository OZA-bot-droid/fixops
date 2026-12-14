package com.fixops.asset.asset.service;

import com.fixops.asset.asset.dto.AssetCategoryResponse;
import com.fixops.asset.asset.dto.AssetCategoryCreateRequest;
import com.fixops.asset.asset.dto.AssetCategoryUpdateRequest;
import com.fixops.asset.asset.dto.AssetBulkCreateRequest;
import com.fixops.asset.asset.dto.AssetCreateRequest;
import com.fixops.asset.asset.dto.AssetResponse;
import com.fixops.asset.asset.dto.AssetUpdateRequest;
import com.fixops.asset.asset.dto.ReportAssetOptionResponse;
import com.fixops.asset.asset.entity.Asset;
import com.fixops.asset.asset.entity.AssetCategory;
import com.fixops.asset.asset.entity.AssetStatus;
import com.fixops.asset.asset.repository.AssetCategoryRepository;
import com.fixops.asset.asset.repository.AssetRepository;
import com.fixops.asset.common.enums.IndustryType;
import com.fixops.asset.location.entity.Location;
import com.fixops.asset.location.entity.LocationStatus;
import com.fixops.asset.location.entity.LocationType;
import com.fixops.asset.location.repository.LocationRepository;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 설비와 Location·AssetCategory 간 소유 범위 및 산업 유형을 검증한다. */
@Service
@Transactional(readOnly = true)
public class AssetService {
    private static final Set<String> RESIDENT_REPORT_CATEGORY_NAMES = Set.of(
            "배관·누수", "욕실·배수", "난방", "전기", "문·창문", "기타");

    private final AssetRepository assets;
    private final AssetCategoryRepository categories;
    private final LocationRepository locations;
    private final AssetCategoryInitializationService categoryInitialization;
    private final AssetCodeGenerator assetCodes;

    public AssetService(AssetRepository assets, AssetCategoryRepository categories, LocationRepository locations,
                        AssetCategoryInitializationService categoryInitialization, AssetCodeGenerator assetCodes) {
        this.assets = assets;
        this.categories = categories;
        this.locations = locations;
        this.categoryInitialization = categoryInitialization;
        this.assetCodes = assetCodes;
    }

    public List<AssetResponse> list(Long organizationId, Long complexId) {
        List<Asset> result = complexId == null
                ? assets.findAllByOrganizationIdAndComplexIdIsNullOrderByIdDesc(organizationId)
                : assets.findAllByOrganizationIdAndComplexIdOrderByIdDesc(organizationId, complexId);
        return result.stream().map(AssetResponse::from).toList();
    }

    /** Household read: only active equipment directly installed in the authorized UNIT. */
    public List<ReportAssetOptionResponse> householdUnitAssets(Long organizationId,Long complexId,Long locationId) {
        Location unit=locations.findByIdAndOrganizationIdAndComplexId(locationId,organizationId,complexId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED"));
        if(unit.getLocationType()!=LocationType.UNIT||unit.getStatus()!=LocationStatus.ACTIVE||!isLocationHierarchyActive(unit))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        return assets.findAllByOrganizationIdAndComplexIdAndLocation_IdAndStatusOrderByIdDesc(
            organizationId,complexId,locationId,AssetStatus.ACTIVE).stream()
            .map(ReportAssetOptionResponse::from).toList();
    }

    /** USER 신고 화면에는 활성 COMMON_AREA 위치에 설치된 활성 설비만 제공한다. */
    public List<ReportAssetOptionResponse> reportOptions(Long organizationId, Long complexId) {
        return assets.findAllByOrganizationIdAndComplexIdAndStatusOrderByIdDesc(
                        organizationId, complexId, AssetStatus.ACTIVE).stream()
                .filter(asset -> asset.getLocation().getLocationType() == LocationType.COMMON_AREA)
                .filter(asset -> isLocationHierarchyActive(asset.getLocation()))
                .map(ReportAssetOptionResponse::from)
                .toList();
    }

    /** HOUSEHOLD 신고 대상: 공용구역 또는 공용시설 카테고리에 속하는 활성 설비 (사유 세대 제외). */
    public List<ReportAssetOptionResponse> householdPublicReportOptions(Long organizationId, Long complexId) {
        Set<Long> publicCategoryIds = new HashSet<>();
        publicFacilityCategories(organizationId).forEach(category -> publicCategoryIds.add(category.id()));

        return assets.findAllByOrganizationIdAndComplexIdAndStatusOrderByIdDesc(
                        organizationId, complexId, AssetStatus.ACTIVE).stream()
                .filter(asset -> asset.getLocation().getLocationType() == LocationType.COMMON_AREA
                        || publicCategoryIds.contains(asset.getCategoryId()))
                .filter(asset -> asset.getLocation().getLocationType() != LocationType.UNIT
                        && asset.getLocation().getLocationType().industryType() == IndustryType.BUILDING)
                .filter(asset -> java.util.Objects.equals(organizationId, asset.getLocation().getOrganizationId())
                        && java.util.Objects.equals(complexId, asset.getLocation().getComplexId()))
                .filter(asset -> isLocationHierarchyActive(asset.getLocation()))
                .map(ReportAssetOptionResponse::from)
                .toList();
    }

    @Transactional
    public List<AssetCategoryResponse> categories(Long organizationId, IndustryType industryType) {
        // First category lookup also repairs organizations created after the database migration ran.
        categoryInitialization.initialize(organizationId, industryType);
        return categories.findAllByOrganizationIdAndIndustryTypeOrderByName(organizationId, industryType).stream()
                .map(AssetCategoryResponse::from).toList();
    }

    /** 주민 신고 유형은 설비 관리용 전체 카테고리와 구분해 여섯 가지만 노출한다. */
    public List<AssetCategoryResponse> reportCategories(Long organizationId) {
        return categories(organizationId, IndustryType.BUILDING).stream()
                .filter(category -> RESIDENT_REPORT_CATEGORY_NAMES.contains(category.name()))
                .toList();
    }

    /** 공용시설 신고용으로 표시된 카테고리만 조직 범위에서 조회한다. */
    public List<AssetCategoryResponse> publicFacilityCategories(Long organizationId) {
        return categories.findAllByOrganizationIdAndIndustryTypeAndPublicReportableTrueOrderByName(
                        organizationId, IndustryType.BUILDING).stream()
                .map(AssetCategoryResponse::from)
                .toList();
    }

    /** 중복 이름은 조직·산업 범위의 DB 제약으로 막고, 충돌은 409로 변환한다. */
    @Transactional
    public AssetCategoryResponse createCategory(AssetCategoryCreateRequest request) {
        try {
            AssetCategory category = categories.saveAndFlush(new AssetCategory(
                    request.organizationId(), request.industryType(), request.name().trim(), normalizeCategoryCode(request.code())));
            return AssetCategoryResponse.from(category);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CATEGORY_ALREADY_EXISTS");
        }
    }

    /** 조직 범위 안에서 이름만 변경해 다른 조직의 카테고리에 영향이 없게 한다. */
    @Transactional
    public AssetCategoryResponse updateCategory(Long id, Long organizationId, AssetCategoryUpdateRequest request) {
        AssetCategory category = findCategory(id, organizationId);
        String code = request.code() == null || request.code().isBlank()
                ? category.getCode() : normalizeCategoryCode(request.code());
        if (!category.getCode().equals(code)
                && categories.existsByOrganizationIdAndIndustryTypeAndCodeAndIdNot(
                        organizationId, category.getIndustryType(), code, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CATEGORY_CODE_ALREADY_EXISTS");
        }
        category.update(request.name().trim(), code);
        try {
            categories.flush();
            return AssetCategoryResponse.from(category);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CATEGORY_ALREADY_EXISTS");
        }
    }

    /** 기존 설비가 참조하는 카테고리는 삭제하지 않아 참조 관계를 보존한다. */
    @Transactional
    public void deleteCategory(Long id, Long organizationId) {
        AssetCategory category = findCategory(id, organizationId);
        if (assets.existsByCategory_IdAndOrganizationId(id, organizationId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CATEGORY_IN_USE");
        }
        categories.delete(category);
    }

    @Transactional
    public AssetResponse create(AssetCreateRequest request, IndustryType organizationIndustry) {
        Location location = findLocation(request.locationId(), request.organizationId(), request.complexId());
        if (location.getLocationType().industryType() != organizationIndustry) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "ORGANIZATION_INDUSTRY_MISMATCH");
        }
        if (!isLocationHierarchyActive(location)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "INACTIVE_LOCATION");
        }
        // 설비 생성 시 조직 소유와 Location의 산업 유형이 모두 맞는 카테고리만 연결한다.
        AssetCategory category = categories.findByIdAndOrganizationIdAndIndustryType(
                        request.categoryId(), request.organizationId(), location.getLocationType().industryType())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "ASSET_CATEGORY_INDUSTRY_MISMATCH"));
        String sitePrefix = assetCodes.sitePrefix(organizationIndustry, request.complexId(), request.siteCode(), location);
        String assetCode = assetCodes.nextCode(request.organizationId(), request.complexId(), category, sitePrefix);
        try {
            Asset asset = assets.saveAndFlush(new Asset(request.organizationId(), request.complexId(), location,
                    category, assetCode, request.name().trim(), trimToNull(request.description())));
            return AssetResponse.from(asset);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CODE_ALREADY_EXISTS");
        }
    }

    /** 모든 위치 검증과 생성이 하나의 트랜잭션에서 성공해야 일괄 등록을 완료한다. */
    @Transactional
    public List<AssetResponse> createBulk(AssetBulkCreateRequest request, IndustryType organizationIndustry) {
        if (new HashSet<>(request.locationIds()).size() != request.locationIds().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DUPLICATE_LOCATION_IDS");
        }
        return request.locationIds().stream()
                .map(locationId -> create(new AssetCreateRequest(
                        request.organizationId(), request.complexId(), locationId, request.categoryId(),
                        request.siteCode(), request.name(), request.description()), organizationIndustry))
                .toList();
    }

    @Transactional
    public AssetResponse update(Long id, Long organizationId, Long complexId, AssetUpdateRequest request) {
        Asset asset = findAsset(id, organizationId, complexId);
        if (request.status() == AssetStatus.ACTIVE
                && !isLocationHierarchyActive(asset.getLocation())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "INACTIVE_LOCATION");
        }
        asset.update(request.name().trim(), trimToNull(request.description()), request.status());
        assets.flush();
        return AssetResponse.from(asset);
    }

    private Location findLocation(Long id, Long organizationId, Long complexId) {
        return (complexId == null
                ? locations.findByIdAndOrganizationIdAndComplexIdIsNull(id, organizationId)
                : locations.findByIdAndOrganizationIdAndComplexId(id, organizationId, complexId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND"));
    }

    private Asset findAsset(Long id, Long organizationId, Long complexId) {
        return (complexId == null
                ? assets.findByIdAndOrganizationIdAndComplexIdIsNull(id, organizationId)
                : assets.findByIdAndOrganizationIdAndComplexId(id, organizationId, complexId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND"));
    }

    private AssetCategory findCategory(Long id, Long organizationId) {
        // 조직 범위 밖의 카테고리는 존재 여부를 노출하지 않도록 찾을 수 없음으로 처리한다.
        return categories.findByIdAndOrganizationId(id, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND"));
    }

    private boolean isLocationHierarchyActive(Location location) {
        Location current = location;
        while (current != null) {
            if (current.getStatus() != LocationStatus.ACTIVE) {
                return false;
            }
            current = current.getParent();
        }
        return true;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private String normalizeCategoryCode(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z0-9]{1,12}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_ASSET_CATEGORY_CODE");
        }
        return normalized;
    }
}
