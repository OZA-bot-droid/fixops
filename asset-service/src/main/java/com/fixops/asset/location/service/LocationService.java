package com.fixops.asset.location.service;

import com.fixops.asset.asset.entity.Asset;
import com.fixops.asset.asset.entity.AssetStatus;
import com.fixops.asset.asset.repository.AssetRepository;
import com.fixops.asset.location.dto.LocationCreateRequest;
import com.fixops.asset.location.dto.LocationResponse;
import com.fixops.asset.location.dto.LocationUpdateRequest;
import com.fixops.asset.location.entity.Location;
import com.fixops.asset.location.entity.LocationStatus;
import com.fixops.asset.location.entity.LocationType;
import com.fixops.asset.location.repository.LocationRepository;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Location 규칙을 적용하고 저장소 작업을 조정한다. */
@Service
@Transactional(readOnly = true)
public class LocationService {
    private final LocationRepository locations;
    private final AssetRepository assets;

    public LocationService(LocationRepository locations, AssetRepository assets) {
        this.locations = locations;
        this.assets = assets;
    }

    public List<LocationResponse> list(Long organizationId, Long complexId) {
        // 단지 ID가 생략된 조회는 complex_id IS NULL인 공장 등의 데이터만 반환한다.
        List<Location> result = complexId == null
                ? locations.findAllByOrganizationIdAndComplexIdIsNullOrderById(organizationId)
                : locations.findAllByOrganizationIdAndComplexIdOrderById(organizationId, complexId);
        return result.stream().map(LocationResponse::from).toList();
    }

    public LocationResponse householdUnit(Long organizationId,Long complexId,Long locationId) {
        Location unit=findInScope(locationId,organizationId,complexId);
        if(unit.getLocationType()!=LocationType.UNIT||unit.getStatus()!=LocationStatus.ACTIVE||!allParentsActive(unit))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        return LocationResponse.from(unit);
    }

    @Transactional
    public LocationResponse create(LocationCreateRequest request) {
        validateBusinessRegistrationNumber(request.locationType(), request.parentId(),
                request.businessRegistrationNumber());
        // 부모가 있으면 동일 조직·단지 내 활성 노드인지 확인한 뒤 문서상 계층 전이도 검사한다.
        Location parent = null;
        if (request.parentId() != null) {
            parent = findInScope(request.parentId(), request.organizationId(), request.complexId());
            if (parent.getStatus() != LocationStatus.ACTIVE || !allParentsActive(parent)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "INACTIVE_PARENT_LOCATION");
            }
            if (!parent.getLocationType().canContain(request.locationType())) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_LOCATION_HIERARCHY");
            }
        } else if (!request.locationType().isRoot()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "ROOT_LOCATION_TYPE_REQUIRED");
        }
        Location saved = locations.saveAndFlush(new Location(request.organizationId(), request.complexId(), parent,
                request.locationType(), request.code().trim(), request.name().trim(),
                trimToNull(request.businessRegistrationNumber())));
        return LocationResponse.from(saved);
    }

    @Transactional
    public LocationResponse update(Long id, Long organizationId, Long complexId,
                                   LocationUpdateRequest request) {
        Location location = findInScope(id, organizationId, complexId);
        // 기존 클라이언트가 번호 필드를 보내지 않아도 등록 번호가 지워지지 않도록 보존한다.
        String businessRegistrationNumber = request.businessRegistrationNumber() == null
                ? location.getBusinessRegistrationNumber() : request.businessRegistrationNumber();
        validateBusinessRegistrationNumber(location.getLocationType(), location.getParentId(),
                businessRegistrationNumber);
        if (request.status() == LocationStatus.ACTIVE && !allParentsActive(location)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "INACTIVE_PARENT_LOCATION");
        }

        LocationStatus previousStatus = location.getStatus();
        location.update(request.code().trim(), request.name().trim(), request.status(),
                trimToNull(businessRegistrationNumber));

        // 위치 상태가 바뀌면 하위 위치와 그 위치에 설치된 설비 상태도 함께 처리한다.
        if (previousStatus != request.status()) {
            List<Location> descendants = updateDescendantStatus(
                    location, organizationId, complexId, request.status());
            Set<Long> subtreeIds = new HashSet<>();
            subtreeIds.add(location.getId());
            Set<Long> activeLocationIds = new HashSet<>();
            if (location.getStatus() == LocationStatus.ACTIVE) {
                activeLocationIds.add(location.getId());
            }
            for (Location descendant : descendants) {
                subtreeIds.add(descendant.getId());
                if (descendant.getStatus() == LocationStatus.ACTIVE) {
                    activeLocationIds.add(descendant.getId());
                }
            }
            updateAssetStatus(organizationId, complexId, subtreeIds, activeLocationIds,
                    request.status(), location.getId());
        }

        locations.flush();
        return LocationResponse.from(location);
    }

    private List<Location> updateDescendantStatus(Location parent, Long organizationId, Long complexId,
                                                  LocationStatus status) {
        List<Location> scopedLocations = complexId == null
                ? locations.findAllByOrganizationIdAndComplexIdIsNullOrderById(organizationId)
                : locations.findAllByOrganizationIdAndComplexIdOrderById(organizationId, complexId);

        Map<Long, List<Location>> childrenByParentId = new HashMap<>();
        for (Location candidate : scopedLocations) {
            if (candidate.getParentId() != null) {
                childrenByParentId.computeIfAbsent(candidate.getParentId(), ignored -> new ArrayList<>())
                        .add(candidate);
            }
        }

        ArrayDeque<Long> pendingParentIds = new ArrayDeque<>();
        Set<Long> visitedIds = new HashSet<>();
        List<Location> descendants = new ArrayList<>();
        pendingParentIds.add(parent.getId());
        while (!pendingParentIds.isEmpty()) {
            Long parentId = pendingParentIds.removeFirst();
            if (!visitedIds.add(parentId)) {
                continue;
            }
            for (Location child : childrenByParentId.getOrDefault(parentId, List.of())) {
                descendants.add(child);
                pendingParentIds.addLast(child.getId());
            }
        }

        Set<Long> subtreeIds = new HashSet<>();
        subtreeIds.add(parent.getId());
        descendants.forEach(descendant -> subtreeIds.add(descendant.getId()));
        if (status == LocationStatus.INACTIVE) {
            // 원래 비활성이던 하위 위치는 건드리지 않고 활성 위치만 원인을 기록해 비활성화한다.
            descendants.forEach(descendant -> descendant.deactivateByLocation(parent.getId()));
        } else {
            // 상위 위치 연동으로 비활성화된 하위 위치만 복구하고 개별 비활성 상태는 보존한다.
            descendants.stream()
                    .filter(descendant -> subtreeIds.contains(descendant.getDeactivatedByLocationId()))
                    .forEach(Location::reactivateByLocation);
        }
        return descendants;
    }

    private boolean allParentsActive(Location location) {
        Location ancestor = location.getParent();
        while (ancestor != null) {
            if (ancestor.getStatus() != LocationStatus.ACTIVE) {
                return false;
            }
            ancestor = ancestor.getParent();
        }
        return true;
    }

    private void updateAssetStatus(Long organizationId, Long complexId, Set<Long> subtreeIds,
                                   Set<Long> activeLocationIds, LocationStatus status,
                                   Long causeLocationId) {
        List<Asset> affectedAssets;
        if (status == LocationStatus.INACTIVE) {
            // 원래 활성 상태였던 설비만 위치 연동 원인을 기록하며 비활성화한다.
            affectedAssets = complexId == null
                    ? assets.findAllByOrganizationIdAndComplexIdIsNullAndLocation_IdInAndStatus(
                            organizationId, subtreeIds, AssetStatus.ACTIVE)
                    : assets.findAllByOrganizationIdAndComplexIdAndLocation_IdInAndStatus(
                            organizationId, complexId, subtreeIds, AssetStatus.ACTIVE);
            affectedAssets.forEach(asset -> asset.deactivateByLocation(causeLocationId));
            return;
        }

        // 실제로 활성 상태가 된 위치의 설비만 복구한다. 개별 비활성 위치의 설비는 유지한다.
        affectedAssets = complexId == null
                ? assets.findAllByOrganizationIdAndComplexIdIsNullAndLocation_IdInAndLocationDeactivatedByIdIn(
                        organizationId, activeLocationIds, subtreeIds)
                : assets.findAllByOrganizationIdAndComplexIdAndLocation_IdInAndLocationDeactivatedByIdIn(
                        organizationId, complexId, activeLocationIds, subtreeIds);
        affectedAssets.forEach(Asset::reactivateByLocation);
    }


    private Location findInScope(Long id, Long organizationId, Long complexId) {
        // 범위 밖 ID는 존재 여부를 노출하지 않도록 동일하게 404 처리한다.
        return (complexId == null
                ? locations.findByIdAndOrganizationIdAndComplexIdIsNull(id, organizationId)
                : locations.findByIdAndOrganizationIdAndComplexId(id, organizationId, complexId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND"));
    }

    private void validateBusinessRegistrationNumber(LocationType type, Long parentId, String number) {
        boolean factoryRoot = type == LocationType.FACTORY && parentId == null;
        if (factoryRoot && (number == null || !number.matches("[0-9]{10}"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "FACTORY_BUSINESS_REGISTRATION_NUMBER_REQUIRED");
        }
        if (!factoryRoot && number != null && !number.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "FACTORY_BUSINESS_REGISTRATION_NUMBER_ONLY");
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
