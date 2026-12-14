-- Source evidence for terminal decisions on legacy direct-join requests only.
-- Does not allow new direct join requests or approvals; no membership is granted.
CREATE TABLE member_join_notification_outbox (
 event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 join_request_id bigint NOT NULL UNIQUE REFERENCES join_requests(id),
 organization_id bigint NOT NULL REFERENCES organizations(id),
 applicant_member_id bigint NOT NULL REFERENCES members(id),
 reviewer_member_id bigint NOT NULL REFERENCES members(id),
 decision varchar(24) NOT NULL CHECK(decision IN ('APPROVED','REJECTED')),
 occurred_at timestamptz NOT NULL,
 published_at timestamptz,
 publish_claim uuid,
 publish_error varchar(40),
 attempt_count integer NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
 next_attempt_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_member_join_notification_pending ON member_join_notification_outbox(next_attempt_at,occurred_at,event_id) WHERE published_at IS NULL;
CREATE FUNCTION capture_member_join_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.status='PENDING_APPROVAL' AND NEW.status IN ('APPROVED','REJECTED')
 AND NEW.reviewed_at IS NOT NULL AND NEW.reviewed_by IS NOT NULL THEN
  INSERT INTO member_join_notification_outbox(join_request_id,organization_id,applicant_member_id,reviewer_member_id,decision,occurred_at)
  SELECT NEW.id,NEW.organization_id,NEW.member_id,NEW.reviewed_by,NEW.status,NEW.reviewed_at
  FROM members m WHERE m.id=NEW.member_id AND m.account_type='PERSONAL' AND NOT m.platform_admin
  ON CONFLICT(join_request_id) DO NOTHING;
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_member_join_notification AFTER UPDATE OF status ON join_requests FOR EACH ROW EXECUTE FUNCTION capture_member_join_notification();
CREATE TABLE member_join_notifications (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 event_id uuid NOT NULL UNIQUE REFERENCES member_join_notification_outbox(event_id),
 applicant_member_id bigint NOT NULL REFERENCES members(id),
 join_request_id bigint NOT NULL REFERENCES join_requests(id),
 organization_id bigint NOT NULL REFERENCES organizations(id),
 decision varchar(24) NOT NULL CHECK(decision IN ('APPROVED','REJECTED')),
 created_at timestamptz NOT NULL DEFAULT now(),
 read_at timestamptz,
 UNIQUE(applicant_member_id,join_request_id)
);
CREATE INDEX ix_member_join_notification_inbox ON member_join_notifications(applicant_member_id,id DESC);
