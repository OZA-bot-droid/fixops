-- Preserve historical NULL roles without guessing their original values.
-- Require a valid role on every new row, including native SQL inserts.
-- Freeze recorded role snapshots; a future evidence-based repair must be an explicit migration.
CREATE FUNCTION enforce_work_order_history_actor_role() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.actor_role IS NULL OR NEW.actor_role NOT IN ('ADMIN', 'TECHNICIAN', 'USER') THEN
            RAISE EXCEPTION 'New work order history requires a valid actor role'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.actor_role IS DISTINCT FROM OLD.actor_role THEN
        RAISE EXCEPTION 'Work order history actor role is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_work_order_history_actor_role
BEFORE INSERT OR UPDATE ON work_order_history
FOR EACH ROW EXECUTE FUNCTION enforce_work_order_history_actor_role();

CREATE TRIGGER trg_work_order_assignment_history_actor_role
BEFORE INSERT OR UPDATE ON work_order_assignment_history
FOR EACH ROW EXECUTE FUNCTION enforce_work_order_history_actor_role();
