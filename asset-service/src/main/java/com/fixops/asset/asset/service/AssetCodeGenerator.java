package com.fixops.asset.asset.service;

import com.fixops.asset.asset.entity.AssetCategory;
import com.fixops.asset.asset.repository.AssetRepository;
import com.fixops.asset.common.enums.IndustryType;
import com.fixops.asset.location.entity.Location;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 단지 코드 또는 공장 사업자등록번호, 카테고리 약어, 순번으로 설비 관리번호를 자동 부여한다. */
@Service
public class AssetCodeGenerator {
    private final JdbcTemplate jdbc;
    private final AssetRepository assets;

    public AssetCodeGenerator(JdbcTemplate jdbc, AssetRepository assets) {
        this.jdbc = jdbc;
        this.assets = assets;
    }

    public String sitePrefix(IndustryType industry, Long complexId, String siteCode, Location location) {
        if (industry == IndustryType.BUILDING) {
            if (complexId == null) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "COMPLEX_REQUIRED");
            }
            // 공식 단지코드를 쓰고, 수동 등록 단지는 Member의 단지 ID를 식별자로 사용한다.
            String prefix = siteCode == null || siteCode.isBlank() ? "C" + complexId : siteCode.trim();
            if (!prefix.matches("[A-Za-z0-9]{1,40}")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_SITE_CODE");
            }
            return prefix.toUpperCase(Locale.ROOT);
        }
        Location root = location;
        while (root.getParent() != null) root = root.getParent();
        String businessNumber = root.getBusinessRegistrationNumber();
        if (businessNumber == null || !businessNumber.matches("[0-9]{10}")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "FACTORY_BUSINESS_REGISTRATION_NUMBER_REQUIRED");
        }
        return businessNumber;
    }

    public String nextCode(Long organizationId, Long complexId, AssetCategory category, String sitePrefix) {
        for (int attempt = 0; attempt < 100; attempt++) {
            Long sequence = jdbc.queryForObject("""
                    INSERT INTO asset_code_sequence (organization_id, site_code, category_id, last_number)
                    VALUES (?, ?, ?, 1)
                    ON CONFLICT (organization_id, site_code, category_id)
                    DO UPDATE SET last_number = asset_code_sequence.last_number + 1
                    RETURNING last_number
                    """, Long.class, organizationId, sitePrefix, category.getId());
            String code = "%s-%s-%04d".formatted(sitePrefix, category.getCode(), sequence);
            boolean exists = complexId == null
                    ? assets.existsByOrganizationIdAndComplexIdIsNullAndAssetCode(organizationId, code)
                    : assets.existsByOrganizationIdAndComplexIdAndAssetCode(organizationId, complexId, code);
            if (!exists) return code;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "ASSET_CODE_SEQUENCE_EXHAUSTED");
    }
}
