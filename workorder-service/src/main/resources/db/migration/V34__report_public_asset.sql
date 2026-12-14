-- Asset Service owns assets; store logical references, not cross-database FKs.
ALTER TABLE report ADD COLUMN asset_id BIGINT CHECK (asset_id > 0);
ALTER TABLE report ADD COLUMN reported_asset_name VARCHAR(200);
ALTER TABLE report ADD COLUMN reported_location_name VARCHAR(200);
ALTER TABLE report ADD CONSTRAINT ck_report_public_asset_labels CHECK (
    (asset_id IS NULL AND reported_asset_name IS NULL AND reported_location_name IS NULL)
    OR (asset_id IS NOT NULL AND reported_asset_name IS NOT NULL AND reported_location_name IS NOT NULL)
);
