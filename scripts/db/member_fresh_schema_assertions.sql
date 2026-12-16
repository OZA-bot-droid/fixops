-- Run ONLY against a disposable database after applying V1..V28 or later.
DO $$
#variable_conflict use_variable
DECLARE
  admin_id bigint; tech_id bigint; personal_id bigint; factory_id bigint; factory_admin_id bigint; hh_id bigint;
  org_id bigint; factory_org bigint; complex_id bigint;
  admin_membership bigint; tech_membership bigint; personal_membership bigint;
  factory_membership bigint; hh_membership bigint; roster_id bigint;
  n bigint; t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['resident_units','resident_enrollments','resident_registration_codes','resident_registration_attempts','direct_resident_applications'] LOOP
    IF to_regclass('public.' || t) IS NOT NULL THEN RAISE EXCEPTION 'Legacy relation exists: %',t; END IF;
  END LOOP;
  FOREACH t IN ARRAY ARRAY['organization_admin_owners','organization_admin_authorities','resident_rosters','roster_entries','roster_import_jobs','roster_staging_rows','household_accounts','household_occupancies','household_occupancy_profiles','household_activation_codes','auth_sessions','verification_challenges','member_phone_contacts','email_find_challenges','member_notifications','notification_event_receipts','visible_member_notifications','visible_member_notifications_personal'] LOOP
    IF to_regclass('public.' || t) IS NULL THEN RAISE EXCEPTION 'Required relation missing: %',t; END IF;
  END LOOP;
  INSERT INTO members(email,password_hash,display_name,email_verified) VALUES ('admin@example.invalid','fixture','Admin',true) RETURNING id INTO admin_id;
  INSERT INTO members(email,password_hash,display_name,email_verified) VALUES ('tech@example.invalid','fixture','Tech',true) RETURNING id INTO tech_id;
  INSERT INTO members(email,password_hash,display_name,email_verified) VALUES ('personal@example.invalid','fixture','Personal',true) RETURNING id INTO personal_id;
  INSERT INTO members(email,password_hash,display_name,email_verified) VALUES ('factory@example.invalid','fixture','Factory',true) RETURNING id INTO factory_id;
  INSERT INTO members(email,password_hash,display_name,email_verified) VALUES ('factory-admin@example.invalid','fixture','Factory admin',true) RETURNING id INTO factory_admin_id;
  INSERT INTO members(email,password_hash,display_name,account_type,login_id,must_change_password) VALUES (NULL,'fixture','101 / 1001','HOUSEHOLD','hh-test-101',true) RETURNING id INTO hh_id;
  INSERT INTO organizations(applicant_id,name,kind,status) VALUES (admin_id,'Fixture building','BUILDING','ACTIVE') RETURNING id INTO org_id;
  INSERT INTO organizations(applicant_id,name,kind,status) VALUES (factory_admin_id,'Fixture factory','FACTORY','ACTIVE') RETURNING id INTO factory_org;
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (org_id,admin_id,'ADMIN') RETURNING id INTO admin_membership;
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (org_id,tech_id,'TECHNICIAN') RETURNING id INTO tech_membership;
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (org_id,personal_id,'USER') RETURNING id INTO personal_membership;
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (factory_org,factory_admin_id,'ADMIN');
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (factory_org,factory_id,'USER') RETURNING id INTO factory_membership;
  INSERT INTO organization_members(organization_id,member_id,role) VALUES (org_id,hh_id,'USER') RETURNING id INTO hh_membership;
  INSERT INTO apartment_complexes(display_name,road_address,verification_status) VALUES ('Fixture complex','Fixture address','VERIFIED') RETURNING id INTO complex_id;
  INSERT INTO complex_managements(complex_id,organization_id,status,requested_by,started_at) VALUES (complex_id,org_id,'ACTIVE',admin_id,now());
  INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (admin_membership,complex_id,'ADMIN','ACTIVE'),(tech_membership,complex_id,'TECHNICIAN','ACTIVE');
  BEGIN
    INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (personal_membership,complex_id,'RESIDENT','ACTIVE');
    RAISE EXCEPTION 'Legacy RESIDENT grant accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    INSERT INTO verification_challenges(id,member_id,purpose,destination_key,code_hash,expires_at) VALUES (gen_random_uuid(),personal_id,'RESIDENT','fixture','fixture',now()+interval '5 minutes');
    RAISE EXCEPTION 'Legacy OTP purpose accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  FOREACH t IN ARRAY ARRAY['EMAIL','PASSWORD_RESET','MEMBER_PHONE','MEMBER_PHONE_DEMO'] LOOP
    INSERT INTO verification_challenges(id,member_id,purpose,destination_key,code_hash,expires_at) VALUES (gen_random_uuid(),personal_id,t,'fixture','fixture',now()+interval '5 minutes');
  END LOOP;
  BEGIN
    INSERT INTO organization_members(organization_id,member_id,role) VALUES (factory_org,admin_id,'USER');
    RAISE EXCEPTION 'Second active membership accepted';
  EXCEPTION WHEN unique_violation THEN NULL; END;
  INSERT INTO household_accounts(member_id,organization_id,complex_id,location_id,building_no,unit_no) VALUES (hh_id,org_id,complex_id,101001,'101','1001');
  INSERT INTO resident_rosters(complex_id,organization_id) VALUES (complex_id,org_id) RETURNING id INTO roster_id;
  INSERT INTO roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status) VALUES (roster_id,'101','1001','Fixture','dummy-cipher','dummy-hmac','ACTIVE');
  UPDATE roster_entries SET status='MOVED_OUT',move_out=current_date WHERE roster_entries.roster_id=roster_id;
  IF NOT EXISTS (SELECT 1 FROM household_accounts WHERE member_id=hh_id AND occupancy_status='VACANT') THEN RAISE EXCEPTION 'Roster changed household state'; END IF;
  BEGIN
    INSERT INTO household_activation_codes(member_id,occupancy_version,code_hash,expires_at,issued_by) VALUES (hh_id,99,'invalid',now()+interval '1 day',admin_id);
    RAISE EXCEPTION 'Activation code accepted without occupancy';
  EXCEPTION WHEN foreign_key_violation THEN NULL; END;
  INSERT INTO household_occupancies(member_id,occupancy_version) VALUES (hh_id,1);
  UPDATE household_accounts SET occupancy_status='ACTIVE',occupancy_version=1 WHERE member_id=hh_id;
  UPDATE members SET must_change_password=false WHERE id=hh_id;
  BEGIN
    INSERT INTO household_occupancies(member_id,occupancy_version) VALUES (hh_id,2);
    RAISE EXCEPTION 'Second open occupancy accepted';
  EXCEPTION WHEN unique_violation THEN NULL; END;
  BEGIN
    INSERT INTO auth_sessions(id,member_id,occupancy_version,expires_at) VALUES (gen_random_uuid(),hh_id,99,now()+interval '1 hour');
    RAISE EXCEPTION 'Session accepted for nonexistent occupancy';
  EXCEPTION WHEN foreign_key_violation THEN NULL; END;
  INSERT INTO auth_sessions(id,member_id,occupancy_version,expires_at) VALUES (gen_random_uuid(),hh_id,1,now()+interval '1 hour');
  INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id) VALUES
    (gen_random_uuid(),admin_membership,'ADMIN',complex_id,999,'WORK_ORDER_REPORTED',1),
    (gen_random_uuid(),tech_membership,'TECHNICIAN',complex_id,999,'WORK_ORDER_ASSIGNED',2),
    (gen_random_uuid(),personal_membership,'USER',complex_id,999,'WORK_ORDER_REPORTED',3),
    (gen_random_uuid(),factory_membership,'USER',NULL,999,'WORK_ORDER_REPORTED',4);
  SELECT count(*) INTO n FROM visible_member_notifications WHERE recipient_membership_id IN (admin_membership,tech_membership,factory_membership);
  IF n<>3 THEN RAISE EXCEPTION 'Expected 3 authorized personal notifications, found %',n; END IF;
  IF EXISTS (SELECT 1 FROM visible_member_notifications WHERE recipient_membership_id=personal_membership) THEN RAISE EXCEPTION 'Building personal USER sees notification'; END IF;
  INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,occupancy_version,recipient_home_location_id) VALUES (gen_random_uuid(),hh_membership,'USER',complex_id,999,'WORK_ORDER_REPORTED',5,1,101001);
  IF NOT EXISTS (SELECT 1 FROM visible_member_notifications WHERE recipient_membership_id=hh_membership AND resource_id=5) THEN RAISE EXCEPTION 'Common-area notification not visible to household'; END IF;
  BEGIN
    INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,occupancy_version,recipient_home_location_id) VALUES (gen_random_uuid(),hh_membership,'USER',complex_id,999,'WORK_ORDER_REPORTED',6,1,101002);
    RAISE EXCEPTION 'Wrong home accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    UPDATE member_notifications SET location_id=1000 WHERE recipient_membership_id=hh_membership;
    RAISE EXCEPTION 'Notification identity mutation accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  UPDATE household_occupancies SET ended_at=now() WHERE member_id=hh_id AND occupancy_version=1;
  INSERT INTO household_occupancies(member_id,occupancy_version) VALUES (hh_id,2);
  UPDATE household_accounts SET occupancy_version=2 WHERE member_id=hh_id;
  IF EXISTS (SELECT 1 FROM visible_member_notifications WHERE recipient_membership_id=hh_membership) THEN RAISE EXCEPTION 'Prior occupancy notification visible'; END IF;
  BEGIN
    INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,occupancy_version,recipient_home_location_id) VALUES (gen_random_uuid(),hh_membership,'USER',complex_id,999,'WORK_ORDER_REPORTED',7,1,101001);
    RAISE EXCEPTION 'Delayed previous occupancy event accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  RAISE NOTICE 'PASS: fresh schema and household/notification assertions';
END $$;

-- V27: the previous fixture has a current occupancy at version 2.
DO $$
DECLARE
  v_member bigint; v_org bigint; v_complex bigint; v_roster bigint;
  v_admin bigint; v_match bigint; v_wrong bigint; v_other_complex bigint; v_other_roster bigint; v_other_entry bigint;
BEGIN
  SELECT member_id,organization_id,complex_id INTO STRICT v_member,v_org,v_complex
    FROM household_accounts WHERE location_id=101001;
  SELECT id INTO STRICT v_admin FROM members WHERE email='admin@example.invalid';
  SELECT id INTO STRICT v_roster FROM resident_rosters WHERE organization_id=v_org AND complex_id=v_complex;
  INSERT INTO roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status)
    VALUES (v_roster,'101','1001','Fixture','dummy-cipher','v27-match','ACTIVE') RETURNING id INTO v_match;
  INSERT INTO roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status,location_id)
    VALUES (v_roster,'101','1001','Fixture','dummy-cipher','v27-wrong-location','ACTIVE',101002) RETURNING id INTO v_wrong;
  INSERT INTO apartment_complexes(display_name,road_address,verification_status)
    VALUES ('V27 other complex','V27 other address','VERIFIED') RETURNING id INTO v_other_complex;
  INSERT INTO resident_rosters(complex_id,organization_id) VALUES(v_other_complex,v_org) RETURNING id INTO v_other_roster;
  INSERT INTO roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status)
    VALUES(v_other_roster,'101','1001','Fixture','dummy-cipher','v27-other-complex','ACTIVE') RETURNING id INTO v_other_entry;
  -- Test placeholders only: SQL constraints do not verify encryption authenticity.
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,name_ciphertext,created_by,updated_by)
      VALUES(v_member,1,'MANUAL','fixture-encrypted-name',v_admin,v_admin);
    RAISE EXCEPTION 'Closed occupancy accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,name_ciphertext,created_by,updated_by)
      VALUES(v_member,99,'MANUAL','fixture-encrypted-name',v_admin,v_admin);
    RAISE EXCEPTION 'Nonexistent occupancy accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,roster_entry_id,name_ciphertext,contact_ciphertext,created_by,updated_by)
      VALUES(v_member,2,'ROSTER',v_wrong,'fixture-name','fixture-contact',v_admin,v_admin);
    RAISE EXCEPTION 'Wrong location accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,roster_entry_id,name_ciphertext,contact_ciphertext,created_by,updated_by)
      VALUES(v_member,2,'ROSTER',v_other_entry,'fixture-name','fixture-contact',v_admin,v_admin);
    RAISE EXCEPTION 'Wrong complex accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  UPDATE roster_entries SET status='MOVED_OUT' WHERE id=v_match;
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,roster_entry_id,name_ciphertext,contact_ciphertext,created_by,updated_by)
      VALUES(v_member,2,'ROSTER',v_match,'fixture-name','fixture-contact',v_admin,v_admin);
    RAISE EXCEPTION 'Moved-out roster entry accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  UPDATE roster_entries SET status='ACTIVE' WHERE id=v_match;
  INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,roster_entry_id,name_ciphertext,contact_ciphertext,created_by,updated_by)
    VALUES(v_member,2,'ROSTER',v_match,'fixture-name','fixture-contact',v_admin,v_admin);
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,name_ciphertext,created_by,updated_by)
      VALUES(v_member,2,'MANUAL','fixture-name',v_admin,v_admin);
    RAISE EXCEPTION 'Duplicate profile accepted';
  EXCEPTION WHEN unique_violation THEN NULL; END;
  BEGIN
    UPDATE household_occupancy_profiles SET occupancy_version=1 WHERE member_id=v_member;
    RAISE EXCEPTION 'Profile identity mutation accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  UPDATE roster_entries SET name='Corrected fixture' WHERE id=v_match;
  IF NOT EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member AND name_ciphertext='fixture-name') THEN
    RAISE EXCEPTION 'Roster correction silently changed profile snapshot';
  END IF;
  UPDATE household_occupancies SET ended_at=now() WHERE member_id=v_member AND occupancy_version=2;
  IF EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member) THEN
    RAISE EXCEPTION 'Closed occupancy retained profile';
  END IF;
  INSERT INTO household_occupancies(member_id,occupancy_version) VALUES(v_member,3);
  UPDATE household_accounts SET occupancy_version=3,occupancy_status='PENDING_ACTIVATION' WHERE member_id=v_member;
  IF EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member) THEN
    RAISE EXCEPTION 'New occupancy inherited personal information';
  END IF;
  BEGIN
    INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,created_by,updated_by)
      VALUES(v_member,3,'MANUAL',v_admin,v_admin);
    RAISE EXCEPTION 'Empty profile accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  INSERT INTO household_occupancy_profiles(member_id,occupancy_version,profile_source,name_ciphertext,created_by,updated_by)
    VALUES(v_member,3,'MANUAL','fixture-manual-name',v_admin,v_admin);
  IF NOT EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member AND occupancy_version=3 AND profile_source='MANUAL' AND roster_entry_id IS NULL) THEN
    RAISE EXCEPTION 'Optional manual profile was not stored';
  END IF;
  RAISE NOTICE 'PASS: occupancy profile scope, source, immutability and purge assertions';
END $$;

-- Phase 6.7h: explicit MANUAL -> ROSTER conversion and transaction rollback.
-- The previous block leaves occupancy 3 in PENDING_ACTIVATION with a MANUAL profile.
DO $$
DECLARE
  v_member bigint; v_org bigint; v_complex bigint; v_admin bigint; v_entry bigint;
  v_created_at timestamptz;
BEGIN
  SELECT member_id,organization_id,complex_id INTO STRICT v_member,v_org,v_complex
    FROM household_accounts WHERE location_id=101001;
  SELECT id INTO STRICT v_admin FROM members WHERE email='admin@example.invalid';
  SELECT e.id INTO STRICT v_entry FROM roster_entries e JOIN resident_rosters r ON r.id=e.roster_id
    WHERE r.organization_id=v_org AND r.complex_id=v_complex AND e.contact_lookup_hmac='v27-match';
  SELECT created_at INTO STRICT v_created_at FROM household_occupancy_profiles
    WHERE member_id=v_member AND occupancy_version=3 AND profile_source='MANUAL';
  -- A failing operation within a subtransaction must not leave the profile replaced.
  BEGIN
    UPDATE household_occupancy_profiles SET profile_source='ROSTER',roster_entry_id=v_entry,
      name_ciphertext='fixture-roster-name',contact_ciphertext='fixture-roster-contact',updated_at=now()
      WHERE member_id=v_member AND occupancy_version=3 AND profile_source='MANUAL';
    IF NOT FOUND THEN RAISE EXCEPTION 'Fixture conversion update missing'; END IF;
    RAISE EXCEPTION 'Expected rollback sentinel' USING ERRCODE='P0002';
  EXCEPTION WHEN no_data_found THEN NULL; END;
  IF NOT EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member AND occupancy_version=3
    AND profile_source='MANUAL' AND roster_entry_id IS NULL AND name_ciphertext='fixture-manual-name') THEN
    RAISE EXCEPTION 'Failed conversion retained replacement';
  END IF;
  UPDATE household_occupancy_profiles SET profile_source='ROSTER',roster_entry_id=v_entry,
      name_ciphertext='fixture-roster-name',contact_ciphertext='fixture-roster-contact',updated_at=now(),updated_by=v_admin
    WHERE member_id=v_member AND occupancy_version=3 AND profile_source='MANUAL';
  IF NOT FOUND THEN RAISE EXCEPTION 'Manual conversion failed'; END IF;
  IF NOT EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member AND occupancy_version=3
    AND profile_source='ROSTER' AND roster_entry_id=v_entry AND created_at=v_created_at AND created_by=v_admin) THEN
    RAISE EXCEPTION 'Conversion did not preserve profile identity';
  END IF;
  BEGIN
    UPDATE household_occupancy_profiles SET created_at=created_at-interval '1 second' WHERE member_id=v_member;
    RAISE EXCEPTION 'Profile creation timestamp mutation accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    UPDATE household_occupancy_profiles SET contact_ciphertext=NULL WHERE member_id=v_member;
    RAISE EXCEPTION 'Incomplete ROSTER profile accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  IF NOT EXISTS(SELECT 1 FROM household_accounts WHERE member_id=v_member AND occupancy_version=3
    AND occupancy_status='PENDING_ACTIVATION') THEN RAISE EXCEPTION 'Profile conversion changed occupancy'; END IF;
  UPDATE household_occupancies SET ended_at=now() WHERE member_id=v_member AND occupancy_version=3;
  UPDATE household_accounts SET occupancy_status='VACANT' WHERE member_id=v_member;
  IF EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member) THEN
    RAISE EXCEPTION 'Converted profile survived occupancy close'; END IF;
  IF NOT EXISTS(SELECT 1 FROM roster_entries WHERE id=v_entry AND status='ACTIVE') THEN
    RAISE EXCEPTION 'Occupancy close changed source roster'; END IF;
  INSERT INTO household_occupancies(member_id,occupancy_version) VALUES(v_member,4);
  UPDATE household_accounts SET occupancy_version=4,occupancy_status='PENDING_ACTIVATION' WHERE member_id=v_member;
  IF EXISTS(SELECT 1 FROM household_occupancy_profiles WHERE member_id=v_member) THEN
    RAISE EXCEPTION 'Next occupancy inherited converted profile'; END IF;
  RAISE NOTICE 'PASS: manual conversion, SQL rollback, immutable metadata and purge';
END $$;

-- V28: owner bootstrap, permanent current owner protection, fail-closed delegation.
DO $$
DECLARE
    v_org bigint; v_owner bigint; v_tech bigint; v_factory bigint; v_factory_owner bigint;
    v_pending bigint; v_unverified bigint; v_new_org bigint; v_new_owner bigint;
BEGIN
    SELECT id INTO STRICT v_org FROM organizations WHERE name='Fixture building';
    SELECT id INTO STRICT v_owner FROM members WHERE email='admin@example.invalid';
    SELECT id INTO STRICT v_tech FROM members WHERE email='tech@example.invalid';
    SELECT id INTO STRICT v_factory FROM organizations WHERE name='Fixture factory';
    SELECT id INTO STRICT v_factory_owner FROM members WHERE email='factory-admin@example.invalid';
    IF NOT EXISTS (SELECT 1 FROM organization_admin_authorities WHERE organization_id=v_org AND member_id=v_owner AND admin_kind='OWNER' AND membership_status='ACTIVE')
       OR NOT EXISTS (SELECT 1 FROM organization_admin_owners WHERE organization_id=v_factory AND owner_member_id=v_factory_owner) THEN
        RAISE EXCEPTION 'Initial owner bootstrap missing';
    END IF;
    BEGIN
        UPDATE organization_members SET role='ADMIN' WHERE organization_id=v_org AND member_id=v_tech;
        RAISE EXCEPTION 'Delegated promotion activated before authorization rollout';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        UPDATE organization_members SET role='TECHNICIAN' WHERE organization_id=v_org AND member_id=v_owner;
        RAISE EXCEPTION 'Owner demotion accepted';
    EXCEPTION WHEN foreign_key_violation THEN NULL; END;
    BEGIN
        UPDATE organization_members SET status='INACTIVE' WHERE organization_id=v_org AND member_id=v_owner;
        RAISE EXCEPTION 'Owner deactivation accepted';
    EXCEPTION WHEN foreign_key_violation THEN NULL; END;
    BEGIN
        DELETE FROM organization_admin_owners WHERE organization_id=v_org;
        RAISE EXCEPTION 'Owner deletion accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        UPDATE organization_admin_owners SET owner_member_id=v_tech WHERE organization_id=v_org;
        RAISE EXCEPTION 'Uncontrolled owner transfer accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO organization_admin_owners(organization_id,owner_member_id) VALUES(v_org,v_owner);
        RAISE EXCEPTION 'Duplicate owner accepted';
    EXCEPTION WHEN unique_violation THEN NULL; END;
    INSERT INTO members(email,password_hash,display_name,email_verified)
      VALUES('v28-new-owner@example.invalid','fixture','New owner',true) RETURNING id INTO v_new_owner;
    INSERT INTO organizations(applicant_id,name,kind,status)
      VALUES(v_new_owner,'V28 approved fixture','FACTORY','PENDING_APPROVAL') RETURNING id INTO v_new_org;
    -- Membership may be flushed before organization status during JPA approval.
    INSERT INTO organization_members(organization_id,member_id,role) VALUES(v_new_org,v_new_owner,'ADMIN');
    UPDATE organizations SET status='ACTIVE' WHERE id=v_new_org;
    IF NOT EXISTS (SELECT 1 FROM organization_admin_owners WHERE organization_id=v_new_org AND owner_member_id=v_new_owner) THEN
        RAISE EXCEPTION 'Pending approval bootstrap failed';
    END IF;
    INSERT INTO members(email,password_hash,display_name,email_verified)
      VALUES('v28-unverified@example.invalid','fixture','Unverified',false) RETURNING id INTO v_unverified;
    INSERT INTO organizations(applicant_id,name,kind,status)
      VALUES(v_unverified,'V28 pending fixture','FACTORY','PENDING_APPROVAL') RETURNING id INTO v_pending;
    BEGIN
        INSERT INTO organization_members(organization_id,member_id,role) VALUES(v_pending,v_unverified,'ADMIN');
        RAISE EXCEPTION 'Unverified owner accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO organization_members(organization_id,member_id,role) VALUES(v_pending,v_owner,'ADMIN');
        RAISE EXCEPTION 'Non-applicant owner accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        UPDATE organizations SET status='ACTIVE' WHERE id=v_pending;
        SET CONSTRAINTS trg_active_organization_requires_owner IMMEDIATE;
        RAISE EXCEPTION 'Active organization without owner accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    IF NOT EXISTS (SELECT 1 FROM organizations WHERE id=v_pending AND status='PENDING_APPROVAL') THEN
        RAISE EXCEPTION 'Failed approval not rolled back';
    END IF;
    RAISE NOTICE 'PASS: organization ownership and delegated activation guard';
END $$;

-- V29: pending delegation cannot grant organization membership or ADMIN privileges.
DO $$
DECLARE
    v_org bigint; v_owner bigint; v_target bigint; v_invite bigint;
BEGIN
    SELECT id INTO STRICT v_org FROM organizations WHERE name='Fixture building';
    SELECT id INTO STRICT v_owner FROM members WHERE email='admin@example.invalid';
    INSERT INTO members(email,password_hash,display_name,email_verified)
        VALUES('v29-admin@example.invalid','fixture','Pending administrator',true) RETURNING id INTO v_target;
    INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
        VALUES(v_org,'v29-admin@example.invalid','v29-fixture-token','ADMIN',v_owner,now()+interval '24 hours') RETURNING id INTO v_invite;
    IF NOT EXISTS(SELECT 1 FROM organization_admin_invitation_states WHERE id=v_invite AND status='INVITED') THEN
        RAISE EXCEPTION 'ADMIN invite state missing'; END IF;
    BEGIN
        INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
            VALUES(v_org,'V29-ADMIN@example.invalid','v29-duplicate','ADMIN',v_owner,now()+interval '24 hours');
        RAISE EXCEPTION 'Duplicate ADMIN invitation accepted';
    EXCEPTION WHEN unique_violation THEN NULL; END;
    BEGIN
        UPDATE invitations SET accepted_at=now() WHERE id=v_invite;
        RAISE EXCEPTION 'Incomplete acceptance accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    UPDATE invitations SET accepted_at=now(),accepted_by=v_target WHERE id=v_invite;
    IF NOT EXISTS(SELECT 1 FROM organization_admin_invitation_states WHERE id=v_invite AND status='PENDING_ACTIVATION')
        OR EXISTS(SELECT 1 FROM organization_members WHERE member_id=v_target) THEN
        RAISE EXCEPTION 'Acceptance did not remain pending'; END IF;
    BEGIN
        INSERT INTO organization_members(organization_id,member_id,role) VALUES(v_org,v_target,'ADMIN');
        RAISE EXCEPTION 'Delegated ADMIN activated too early';
    EXCEPTION WHEN check_violation THEN NULL; END;
    UPDATE invitations SET revoked_at=now() WHERE id=v_invite;
    IF NOT EXISTS(SELECT 1 FROM organization_admin_invitation_states WHERE id=v_invite AND status='REVOKED') THEN
        RAISE EXCEPTION 'Pending invitation not revoked'; END IF;
    INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
        VALUES(v_org,'v29-admin@example.invalid','v29-reissue','ADMIN',v_owner,now()-interval '1 second');
    IF NOT EXISTS(SELECT 1 FROM organization_admin_invitation_states WHERE organization_id=v_org AND email='v29-admin@example.invalid' AND status='EXPIRED') THEN
        RAISE EXCEPTION 'Expired invitation state missing'; END IF;
    RAISE NOTICE 'PASS: administrator invitation preparation and fail-closed activation';
END $$;

-- V30: proposed scope is restricted to active verified complexes of the issuing owner.
DO $$
DECLARE
  v_org bigint; v_owner bigint; v_complex bigint; v_other bigint; v_invite bigint; v_tech bigint;
BEGIN
  SELECT id INTO STRICT v_org FROM organizations WHERE name='Fixture building';
  SELECT id INTO STRICT v_owner FROM members WHERE email='admin@example.invalid';
  SELECT id INTO STRICT v_complex FROM apartment_complexes WHERE display_name='Fixture complex';
  SELECT id INTO STRICT v_other FROM apartment_complexes WHERE display_name='V27 other complex';
  INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
    VALUES(v_org,'v30-admin@example.invalid','v30-admin-token','ADMIN',v_owner,now()+interval '24 hours') RETURNING id INTO v_invite;
  INSERT INTO admin_invitation_complex_scopes VALUES(v_invite,v_complex);
  BEGIN
    INSERT INTO admin_invitation_complex_scopes VALUES(v_invite,v_other);
    RAISE EXCEPTION 'Unmanaged complex accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  BEGIN
    INSERT INTO admin_invitation_complex_scopes VALUES(v_invite,v_complex);
    RAISE EXCEPTION 'Duplicate complex accepted';
  EXCEPTION WHEN unique_violation THEN NULL; END;
  INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
    VALUES(v_org,'v30-tech@example.invalid','v30-tech-token','TECHNICIAN',v_owner,now()+interval '24 hours') RETURNING id INTO v_tech;
  BEGIN
    INSERT INTO admin_invitation_complex_scopes VALUES(v_tech,v_complex);
    RAISE EXCEPTION 'Non-admin invitation scope accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  UPDATE invitations SET revoked_at=now() WHERE id=v_invite;
  BEGIN
    UPDATE admin_invitation_complex_scopes SET complex_id=v_complex WHERE invitation_id=v_invite;
    RAISE EXCEPTION 'Revoked invitation scope accepted';
  EXCEPTION WHEN check_violation THEN NULL; END;
  RAISE NOTICE 'PASS: administrator invitation scope preparation';
END $$;


-- V31: permission preparation is not an effective grant; scope is not a wildcard.
DO $$
DECLARE
    v_org bigint; v_owner bigint; v_complex bigint; v_other bigint; v_invite bigint; v_tech bigint;
    v_factory bigint; v_factory_owner bigint; v_factory_invite bigint; v_owner_membership bigint;
BEGIN
    SELECT id INTO STRICT v_org FROM organizations WHERE name='Fixture building';
    SELECT id INTO STRICT v_owner FROM members WHERE email='admin@example.invalid';
    SELECT id INTO STRICT v_complex FROM apartment_complexes WHERE display_name='Fixture complex';
    SELECT id INTO STRICT v_other FROM apartment_complexes WHERE display_name='V27 other complex';
    SELECT id INTO STRICT v_owner_membership FROM organization_members WHERE organization_id=v_org AND member_id=v_owner;
    SELECT id,applicant_id INTO STRICT v_factory,v_factory_owner FROM organizations WHERE name='V28 approved fixture';
    IF (SELECT count(*) FROM admin_permission_catalog) <> 37
        OR (SELECT count(*) FROM admin_permission_bundles) <> 10 THEN
        RAISE EXCEPTION 'Permission catalog not seeded';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM admin_permission_catalog
        WHERE code = 'HOUSEHOLD_PASSWORD_RESET'
          AND building_scope = 'COMPLEX'
          AND factory_allowed = false
    ) THEN
        RAISE EXCEPTION 'Household password reset permission not seeded';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM admin_permission_bundle_items
        WHERE bundle_code = 'HOUSEHOLD'
          AND permission_code = 'HOUSEHOLD_PASSWORD_RESET'
    ) THEN
        RAISE EXCEPTION 'Household password reset bundle not seeded';
    END IF;
    INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
        VALUES(v_org,'v31-admin@example.invalid','v31-admin-token','ADMIN',v_owner,now()+interval '24 hours') RETURNING id INTO v_invite;
    INSERT INTO admin_invitation_complex_scopes VALUES(v_invite,v_complex);
    INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES
        (v_invite,v_complex,'ASSET_READ'),(v_invite,NULL,'STOCK_READ');
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,NULL,'ASSET_READ');
        RAISE EXCEPTION 'Complex permission accepted without complex';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,v_complex,'STOCK_READ');
        RAISE EXCEPTION 'Organization permission disguised as complex permission';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,v_other,'ASSET_READ');
        RAISE EXCEPTION 'Unassigned complex permission accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,NULL,'STOCK_READ');
        RAISE EXCEPTION 'Duplicate organization permission accepted';
    EXCEPTION WHEN unique_violation THEN NULL; END;
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,NULL,'ADMIN_INVITE');
        RAISE EXCEPTION 'Unknown or reserved permission accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    DELETE FROM admin_invitation_complex_scopes WHERE invitation_id=v_invite AND complex_id=v_complex;
    IF EXISTS(SELECT 1 FROM admin_invitation_permissions WHERE invitation_id=v_invite AND complex_id=v_complex)
       OR NOT EXISTS(SELECT 1 FROM admin_invitation_permissions WHERE invitation_id=v_invite AND complex_id IS NULL AND permission_code='STOCK_READ') THEN
        RAISE EXCEPTION 'Scope deletion did not isolate dependent permissions';
    END IF;
    UPDATE invitations SET revoked_at=now() WHERE id=v_invite;
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_invite,NULL,'PART_READ');
        RAISE EXCEPTION 'Revoked invitation permission accepted';
    EXCEPTION WHEN check_violation THEN NULL; END;
    INSERT INTO invitations(organization_id,email,token_hash,role,created_by,expires_at)
        VALUES(v_factory,'v31-factory@example.invalid','v31-factory-token','ADMIN',v_factory_owner,now()+interval '24 hours') RETURNING id INTO v_factory_invite;
    INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_factory_invite,NULL,'ASSET_READ');
    BEGIN
        INSERT INTO admin_invitation_permissions(invitation_id,complex_id,permission_code) VALUES(v_factory_invite,NULL,'ROSTER_READ');
        RAISE EXCEPTION 'Factory accepted residential permission';
    EXCEPTION WHEN check_violation THEN NULL; END;
    BEGIN
        INSERT INTO organization_member_permissions(organization_member_id,complex_id,permission_code,granted_by)
            VALUES(v_owner_membership,NULL,'STOCK_READ',v_owner);
        RAISE EXCEPTION 'Effective grants enabled before complete authorization';
    EXCEPTION WHEN check_violation THEN NULL; END;
    IF EXISTS(SELECT 1 FROM organization_member_permissions) THEN RAISE EXCEPTION 'Effective permissions must remain empty'; END IF;
    RAISE NOTICE 'PASS: administrator permission catalog and preparation scope';
END $$;

-- Phase 6.7.5e-1: SQL mirror of AdminPermissionPolicy.CHECK.
CREATE FUNCTION pg_temp.check_admin_permission(p_code text,p_complex bigint,p_org bigint,p_actor bigint) RETURNS boolean LANGUAGE sql AS $$
select exists (
          select 1 from organization_members om
          join organizations o on o.id=om.organization_id and o.status='ACTIVE'
          join members m on m.id=om.member_id and m.account_type='PERSONAL'
            and m.email_verified and not m.platform_admin
          join admin_permission_catalog p on p.code=p_code
          cross join (select cast(p_complex as bigint) as complex_id) requested
          where om.organization_id=p_org and om.member_id=p_actor and om.role='ADMIN' and om.status='ACTIVE'
            and ((o.kind='FACTORY' and p.factory_allowed and requested.complex_id is null)
              or (o.kind='BUILDING' and p.building_scope='ORG' and requested.complex_id is null)
              or (o.kind='BUILDING' and p.building_scope='COMPLEX' and requested.complex_id is not null
                and exists (select 1 from member_complex_access a
                  join complex_managements cm on cm.organization_id=o.id and cm.complex_id=a.complex_id and cm.status='ACTIVE'
                  join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                  where a.organization_member_id=om.id and a.complex_id=requested.complex_id
                    and a.access_scope='ADMIN' and a.status='ACTIVE')))
            and (exists (select 1 from organization_admin_owners own
                  where own.organization_id=o.id and own.owner_member_id=om.member_id)
              or exists (select 1 from organization_member_permissions g
                  where g.organization_member_id=om.id and g.permission_code=p.code
                    and g.complex_id is not distinct from requested.complex_id))
        );
$$;
DO $$
DECLARE
  b_org bigint; b_owner bigint; b_complex bigint; b_tech bigint; f_org bigint; f_owner bigint;
BEGIN
  SELECT id,applicant_id INTO STRICT b_org,b_owner FROM organizations WHERE name='Fixture building';
  SELECT complex_id INTO STRICT b_complex FROM household_accounts WHERE location_id=101001;
  SELECT id INTO STRICT b_tech FROM members WHERE email='tech@example.invalid';
  SELECT id,applicant_id INTO STRICT f_org,f_owner FROM organizations WHERE name='V28 approved fixture';
  IF NOT pg_temp.check_admin_permission('ROSTER_READ',b_complex,b_org,b_owner) THEN RAISE EXCEPTION 'Owner valid complex denied'; END IF;
  IF NOT pg_temp.check_admin_permission('STOCK_READ',NULL,b_org,b_owner) THEN RAISE EXCEPTION 'Owner organization permission denied'; END IF;
  IF NOT pg_temp.check_admin_permission('ASSET_READ',NULL,f_org,f_owner) THEN RAISE EXCEPTION 'Factory owner denied'; END IF;
  IF pg_temp.check_admin_permission('ROSTER_READ',NULL,b_org,b_owner)
     OR pg_temp.check_admin_permission('STOCK_READ',b_complex,b_org,b_owner)
     OR pg_temp.check_admin_permission('ROSTER_READ',b_complex,b_org,b_tech)
     OR pg_temp.check_admin_permission('ASSET_READ',NULL,f_org,b_owner)
     OR pg_temp.check_admin_permission('ROSTER_READ',NULL,f_org,f_owner)
     OR pg_temp.check_admin_permission('UNKNOWN_CODE',NULL,b_org,b_owner) THEN
     RAISE EXCEPTION 'Invalid administrative scope accepted';
  END IF;
  RAISE NOTICE 'PASS: live administrative permission predicate';
END $$;
DROP FUNCTION pg_temp.check_admin_permission(text,bigint,bigint,bigint);


-- Phase 6.7.5f-1: SQL mirror of AdminPermissionPolicy.BATCH_CHECK.
CREATE FUNCTION pg_temp.check_admin_batch(p_codes text,p_complex bigint,p_org bigint,p_actor bigint)
RETURNS TABLE(membership_id bigint,kind varchar,is_owner boolean) LANGUAGE sql AS $$
with requested as (
          select unnest(string_to_array(p_codes, ',')) as code, cast(p_complex as bigint) as complex_id
        ), actor as (
          select om.id as membership_id,o.kind,
            exists(select 1 from organization_admin_owners own
              where own.organization_id=o.id and own.owner_member_id=om.member_id) as is_owner
          from organization_members om
          join organizations o on o.id=om.organization_id and o.status='ACTIVE'
          join members m on m.id=om.member_id and m.account_type='PERSONAL'
            and m.email_verified and not m.platform_admin
          where om.organization_id=p_org and om.member_id=p_actor and om.role='ADMIN' and om.status='ACTIVE'
        )
        select a.membership_id,a.kind,a.is_owner from actor a
        where exists(select 1 from requested)
          and not exists (
            select 1 from requested r left join admin_permission_catalog p on p.code=r.code
            where p.code is null or (
              ((a.kind='FACTORY' and p.factory_allowed and r.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='ORG' and r.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='COMPLEX' and r.complex_id is not null
                  and exists(select 1 from member_complex_access ca
                    join organization_members om on om.id=ca.organization_member_id
                    join complex_managements cm on cm.complex_id=ca.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                    join apartment_complexes c on c.id=ca.complex_id and c.verification_status='VERIFIED'
                    where ca.organization_member_id=a.membership_id and ca.complex_id=r.complex_id
                      and ca.access_scope='ADMIN' and ca.status='ACTIVE')))
              and (a.is_owner or exists(select 1 from organization_member_permissions g
                where g.organization_member_id=a.membership_id and g.permission_code=p.code
                  and g.complex_id is not distinct from r.complex_id))
            ) is not true
          );
$$;
DO $$
DECLARE
  b_org bigint; b_owner bigint; b_complex bigint; b_tech bigint; f_org bigint; f_owner bigint; other_complex bigint;
BEGIN
  SELECT id,applicant_id INTO STRICT b_org,b_owner FROM organizations WHERE name='Fixture building';
  SELECT complex_id INTO STRICT b_complex FROM household_accounts WHERE location_id=101001;
  SELECT id INTO STRICT b_tech FROM members WHERE email='tech@example.invalid';
  SELECT id,applicant_id INTO STRICT f_org,f_owner FROM organizations WHERE name='V28 approved fixture';
  SELECT id INTO STRICT other_complex FROM apartment_complexes WHERE display_name='V27 other complex';
  IF NOT EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ,LOCATION_READ',b_complex,b_org,b_owner) WHERE is_owner)
     OR NOT EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('PART_READ,STOCK_READ',NULL,b_org,b_owner) WHERE is_owner)
     OR NOT EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('WORKORDER_READ,WORKORDER_ASSIGN',NULL,f_org,f_owner) WHERE is_owner) THEN
    RAISE EXCEPTION 'Valid batch denied';
  END IF;
  IF EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ,UNKNOWN_CODE',b_complex,b_org,b_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ,STOCK_READ',b_complex,b_org,b_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ,STOCK_READ',NULL,b_org,b_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ',other_complex,b_org,b_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ',b_complex,b_org,b_tech))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ',NULL,f_org,b_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('ASSET_READ,ROSTER_READ',NULL,f_org,f_owner))
     OR EXISTS(SELECT 1 FROM pg_temp.check_admin_batch('',NULL,b_org,b_owner)) THEN
    RAISE EXCEPTION 'Invalid or partial batch allowed';
  END IF;
  RAISE NOTICE 'PASS: batch administrative permission predicate';
END $$;
DROP FUNCTION pg_temp.check_admin_batch(text,bigint,bigint,bigint);


-- V34: additive notification metadata; legacy rows retain unknown wire version.
DO $$
DECLARE
 v_membership bigint; v_complex bigint; v_id bigint;
BEGIN
 SELECT om.id,c.id INTO STRICT v_membership,v_complex
 FROM organization_members om JOIN members m ON m.id=om.member_id
 JOIN organizations o ON o.id=om.organization_id
 CROSS JOIN apartment_complexes c
 WHERE m.email='admin@example.invalid' AND o.name='Fixture building' AND c.display_name='Fixture complex';
 INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,event_type,resource_id)
 VALUES ('34a00000-0000-4000-8000-000000000001',v_membership,'ADMIN',v_complex,'WORK_ORDER_REPORTED',34001)
 RETURNING id INTO v_id;
 IF NOT EXISTS(SELECT 1 FROM member_notifications WHERE id=v_id AND schema_version IS NULL
   AND source_service IS NULL AND resource_type IS NULL AND operation_id IS NULL) THEN
   RAISE EXCEPTION 'Legacy notification metadata changed';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM visible_member_notifications WHERE id=v_id) THEN
   RAISE EXCEPTION 'Legacy owner visibility changed';
 END IF;
 BEGIN
   INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,event_type,resource_id,schema_version,source_service,resource_type)
   VALUES ('34a00000-0000-4000-8000-000000000002',v_membership,'ADMIN',v_complex,'ASSET_REGISTERED',34002,4,'ASSET','ASSET');
   RAISE EXCEPTION 'V4 admission unexpectedly opened';
 EXCEPTION WHEN check_violation THEN NULL; END;
 BEGIN
   UPDATE member_notifications SET source_service='ASSET' WHERE id=v_id;
   RAISE EXCEPTION 'Partial legacy metadata accepted';
 EXCEPTION WHEN check_violation THEN NULL; END;
 -- Temporarily remove only the admission gate inside a rolled-back subtransaction:
 -- verify independent event contract and visibility defenses without enabling V4.
 BEGIN
   ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed;
   INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,event_type,resource_id,schema_version,source_service,resource_type)
   VALUES ('34a00000-0000-4000-8000-000000000003',v_membership,'ADMIN',v_complex,'ASSET_REGISTERED',34003,4,'ASSET','ASSET')
   RETURNING id INTO v_id;
   IF EXISTS(SELECT 1 FROM visible_member_notifications WHERE id=v_id) THEN RAISE EXCEPTION 'Unadmitted V4 visible'; END IF;
   BEGIN
     UPDATE member_notifications SET source_service='INVENTORY' WHERE id=v_id;
     RAISE EXCEPTION 'Invalid source accepted';
   EXCEPTION WHEN check_violation THEN NULL; END;
   RAISE SQLSTATE 'P0034' USING MESSAGE='Rollback admission test';
 EXCEPTION WHEN SQLSTATE 'P0034' THEN NULL; END;
 IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='member_notifications'::regclass AND conname='chk_notification_v4_admission_closed') THEN
   RAISE EXCEPTION 'Admission gate missing';
 END IF;
 RAISE NOTICE 'PASS: V34 notification metadata, legacy visibility and closed V4 admission';
END $$;
