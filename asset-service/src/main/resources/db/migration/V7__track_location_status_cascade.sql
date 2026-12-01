-- 상위 위치 연동으로 비활성화된 하위 위치만 복구하도록 원인 위치를 기록한다.
ALTER TABLE location
    ADD COLUMN deactivated_by_location_id BIGINT;

ALTER TABLE location
    ADD CONSTRAINT fk_location_deactivated_by
        FOREIGN KEY (deactivated_by_location_id) REFERENCES location(id);

CREATE INDEX ix_location_deactivated_by
    ON location (organization_id, complex_id, deactivated_by_location_id)
    WHERE deactivated_by_location_id IS NOT NULL;
