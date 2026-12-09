ALTER TABLE report ADD COLUMN reporter_occupancy_version BIGINT CHECK (reporter_occupancy_version > 0);
CREATE INDEX idx_report_occupancy_scope ON report(reported_by, organization_id, complex_id, location_id, reporter_occupancy_version);
