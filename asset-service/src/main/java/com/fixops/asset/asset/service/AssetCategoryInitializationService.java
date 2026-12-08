package com.fixops.asset.asset.service;

import com.fixops.asset.common.enums.IndustryType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 조직의 산업 유형에 맞는 기본 카테고리를 최초 한 번만 준비한다. */
@Service
public class AssetCategoryInitializationService {
    private final JdbcTemplate jdbc;

    public AssetCategoryInitializationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void initialize(long organizationId, IndustryType industryType) {
        // 조직별 초기화 기록의 유일 키로 동시 요청과 재시도에서 중복 생성을 막는다.
        int firstInitialization = jdbc.update("""
                INSERT INTO asset_category_initialization (organization_id, industry_type)
                VALUES (?, ?)
                ON CONFLICT (organization_id, industry_type) DO NOTHING
                """, organizationId, industryType.name());
        if (firstInitialization == 0) return;

        jdbc.update("""
                INSERT INTO asset_category (organization_id, industry_type, name, code, public_reportable)
                SELECT ?, industry_type, name, code, public_reportable
                FROM asset_category_default
                WHERE industry_type = ?
                ON CONFLICT (organization_id, industry_type, name) DO NOTHING
                """, organizationId, industryType.name());
    }
}
