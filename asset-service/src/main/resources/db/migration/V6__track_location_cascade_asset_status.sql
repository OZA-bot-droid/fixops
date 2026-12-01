-- 위치 비활성화로 자동 변경된 설비만 해당 위치 복구 시 되살릴 수 있도록 원인 위치를 기록한다.
ALTER TABLE asset
    ADD COLUMN location_deactivated_by_id BIGINT;

ALTER TABLE asset
    ADD CONSTRAINT fk_asset_location_deactivated_by
        FOREIGN KEY (location_deactivated_by_id) REFERENCES location(id);

CREATE INDEX ix_asset_location_deactivated_by
    ON asset (organization_id, complex_id, location_deactivated_by_id)
    WHERE location_deactivated_by_id IS NOT NULL;
