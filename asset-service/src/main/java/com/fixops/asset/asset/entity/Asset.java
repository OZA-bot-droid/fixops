package com.fixops.asset.asset.entity;

import com.fixops.asset.location.entity.Location;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Location과 분류를 참조하는 Asset 서비스 소유 설비. */
@Entity
@Table(name = "asset")
public class Asset {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull @Positive
    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Positive
    @Column(name = "complex_id")
    private Long complexId;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false)
    private Location location;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private AssetCategory category;

    @NotBlank @Size(max = 100)
    @Column(name = "asset_code", nullable = false, length = 100)
    private String assetCode;

    @NotBlank @Size(max = 200)
    @Column(nullable = false, length = 200)
    private String name;

    @Size(max = 2000)
    @Column(length = 2000)
    private String description;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AssetStatus status = AssetStatus.ACTIVE;

    // 상위 위치 상태 연동으로 비활성화된 경우 원인이 된 위치 ID를 기록한다.
    @Column(name = "location_deactivated_by_id")
    private Long locationDeactivatedById;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Asset() {}

    public Asset(Long organizationId, Long complexId, Location location, AssetCategory category,
                 String assetCode, String name, String description) {
        this.organizationId = organizationId;
        this.complexId = complexId;
        this.location = location;
        this.category = category;
        this.assetCode = assetCode;
        this.name = name;
        this.description = description;
    }

    public Long getId() { return id; }
    public Long getOrganizationId() { return organizationId; }
    public Long getComplexId() { return complexId; }
    public Location getLocation() { return location; }
    public Long getLocationId() { return location.getId(); }
    public Long getCategoryId() { return category.getId(); }
    public String getCategoryName() { return category.getName(); }
    public String getAssetCode() { return assetCode; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public AssetStatus getStatus() { return status; }
    public Long getLocationDeactivatedById() { return locationDeactivatedById; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void update(String name, String description, AssetStatus status) {
        this.name = name;
        this.description = description;
        if (this.status != status) {
            // 사용자가 직접 상태를 바꾸면 자동 비활성화 원인을 해제한다.
            this.locationDeactivatedById = null;
        }
        this.status = status;
    }

    /** 활성 설비만 위치 연동 비활성화하여 원래 비활성 설비 상태를 보존한다. */
    public void deactivateByLocation(Long locationId) {
        if (status == AssetStatus.ACTIVE) {
            status = AssetStatus.INACTIVE;
            locationDeactivatedById = locationId;
        }
    }

    /** 위치 연동으로 비활성화된 설비만 상위 위치 복구 시 다시 활성화한다. */
    public void reactivateByLocation() {
        if (locationDeactivatedById != null) {
            status = AssetStatus.ACTIVE;
            locationDeactivatedById = null;
        }
    }
}
