-- Retire legacy direct-join event capture, keeping V42 data and Flyway history intact.
DROP TRIGGER IF EXISTS trg_member_join_notification ON join_requests;
CREATE TABLE organization_notification_outbox (
 event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 organization_id bigint NOT NULL REFERENCES organizations(id),
 applicant_member_id bigint NOT NULL REFERENCES members(id),
 actor_member_id bigint NOT NULL REFERENCES members(id),
 event_type varchar(32) NOT NULL CHECK(event_type IN ('ORGANIZATION_REQUESTED','ORGANIZATION_APPROVED','ORGANIZATION_REJECTED')),
 occurred_at timestamptz NOT NULL,
 published_at timestamptz, publish_claim uuid, publish_error varchar(40),
 attempt_count integer NOT NULL DEFAULT 0 CHECK(attempt_count>=0), next_attempt_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(organization_id,event_type)
);
CREATE INDEX ix_org_notification_pending ON organization_notification_outbox(next_attempt_at,occurred_at,event_id) WHERE published_at IS NULL;
CREATE TABLE organization_notifications (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 event_id uuid NOT NULL REFERENCES organization_notification_outbox(event_id),
 recipient_member_id bigint NOT NULL REFERENCES members(id),
 created_at timestamptz NOT NULL DEFAULT now(), read_at timestamptz,
 UNIQUE(event_id,recipient_member_id)
);
CREATE INDEX ix_org_notification_recipient ON organization_notifications(recipient_member_id,id DESC);
CREATE FUNCTION capture_organization_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.status='PENDING_APPROVAL' THEN
   INSERT INTO organization_notification_outbox(organization_id,applicant_member_id,actor_member_id,event_type,occurred_at)
   SELECT NEW.id,NEW.applicant_id,NEW.applicant_id,'ORGANIZATION_REQUESTED',NEW.created_at
   FROM members m WHERE m.id=NEW.applicant_id AND m.account_type='PERSONAL' AND m.email_verified AND NOT m.platform_admin
   ON CONFLICT(organization_id,event_type) DO NOTHING;
  END IF;
 ELSIF OLD.status='PENDING_APPROVAL' AND NEW.status IN ('ACTIVE','REJECTED') AND NEW.reviewed_by IS NOT NULL AND NEW.reviewed_at IS NOT NULL THEN
  INSERT INTO organization_notification_outbox(organization_id,applicant_member_id,actor_member_id,event_type,occurred_at)
  SELECT NEW.id,NEW.applicant_id,NEW.reviewed_by,CASE NEW.status WHEN 'ACTIVE' THEN 'ORGANIZATION_APPROVED' ELSE 'ORGANIZATION_REJECTED' END,NEW.reviewed_at
  FROM members m WHERE m.id=NEW.applicant_id AND m.account_type='PERSONAL' AND NOT m.platform_admin
  ON CONFLICT(organization_id,event_type) DO NOTHING;
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_organization_notification AFTER INSERT OR UPDATE OF status ON organizations FOR EACH ROW EXECUTE FUNCTION capture_organization_notification();
