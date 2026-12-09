-- Never infer historical home from report target or current occupancy.
ALTER TABLE report ADD COLUMN reporter_home_location_id BIGINT CHECK (reporter_home_location_id>0);
ALTER TABLE report ADD CONSTRAINT chk_report_home_scope CHECK (
 (reporter_occupancy_version IS NULL AND reporter_home_location_id IS NULL)
 OR (reporter_occupancy_version IS NOT NULL AND reporter_home_location_id IS NOT NULL AND complex_id IS NOT NULL)
) NOT VALID;
-- NOT VALID keeps any historical incomplete records quarantined, but enforces new writes.
CREATE FUNCTION guard_report_home_location() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.reporter_home_location_id IS DISTINCT FROM NEW.reporter_home_location_id THEN
  RAISE EXCEPTION 'Reporter home location is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_report_home_location_immutable BEFORE UPDATE OF reporter_home_location_id ON report
 FOR EACH ROW EXECUTE FUNCTION guard_report_home_location();
