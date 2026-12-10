package com.fixops.member.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4PersonalRecipientPolicyPostgresTest extends NotificationV4RecipientPolicyPostgresTest {
    private NotificationV4PersonalRecipientPolicy personal(){return new NotificationV4PersonalRecipientPolicy(db);}
    private NotificationEventV4Decoder.Event targeted(NotificationEventV4Decoder.Type type,long org,Long complex,NotificationEventV4Decoder.Subject subject){
        return new NotificationEventV4Decoder.Event(UUID.randomUUID(),type,Instant.EPOCH,org,complex,null,1,null,null,subject);
    }
    private List<Long> ids(NotificationEventV4Decoder.Event e){
        return personal().candidates(e).stream().map(NotificationV4PersonalRecipientPolicy.Recipient::membershipId).toList();
    }
    @Test void inventoryDecisionTargetsOnlyCurrentRequester(){
        Owner o=owner("BUILDING");long c=complex(o);long actor=member();
        long tech=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN') RETURNING id",Long.class,o.org(),actor);
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'TECHNICIAN','ACTIVE')",tech,c);
        var e=targeted(NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED,o.org(),c,new NotificationEventV4Decoder.Decision(actor,"APPROVED"));
        assertEquals(List.of(tech),ids(e));
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",tech,c);
        assertTrue(ids(e).isEmpty());
    }
    @Test void aiRequesterRequiresCurrentAdminAndExactComplex(){
        Owner o=owner("BUILDING");long c=complex(o);Owner foreign=owner("BUILDING");long other=complex(foreign);
        var type=NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED;
        var subject=new NotificationEventV4Decoder.Requester(o.member());
        assertEquals(List.of(o.membership()),ids(targeted(type,o.org(),c,subject)));
        assertTrue(ids(targeted(type,o.org(),other,subject)).isEmpty());
        assertTrue(ids(targeted(type,o.org(),null,subject)).isEmpty());
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",o.membership(),c);
        assertTrue(ids(targeted(type,o.org(),c,subject)).isEmpty());
    }
    @Test void factoryBookingUserAndForeignMember(){
        Owner o=owner("FACTORY");Owner foreign=owner("FACTORY");
        long actor=member();
        long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'USER') RETURNING id",Long.class,o.org(),actor);
        var type=NotificationEventV4Decoder.Type.BOOKING_CONFIRMED;
        var subject=new NotificationEventV4Decoder.Booking(1,actor,null,null);
        assertEquals(List.of(membership),ids(targeted(type,o.org(),null,subject)));
        assertTrue(ids(targeted(type,foreign.org(),null,subject)).isEmpty());
        db.update("UPDATE organization_members SET status='INACTIVE' WHERE id=?",membership);
        assertTrue(ids(targeted(type,o.org(),null,subject)).isEmpty());
    }
    @Test void householdSnapshotNeverFollowsNewOccupancy(){
        Owner o=owner("BUILDING");long c=complex(o);
        long actor=db.queryForObject("INSERT INTO members(email,password_hash,display_name,account_type,login_id,must_change_password) VALUES (NULL,'fixture','Fixture','HOUSEHOLD',?,true) RETURNING id",Long.class,"hh-notify-"+(++seq));
        long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'USER') RETURNING id",Long.class,o.org(),actor);
        db.update("INSERT INTO household_accounts(member_id,organization_id,complex_id,location_id,building_no,unit_no) VALUES (?,?,?,101001,'101','1001')",actor,o.org(),c);
        db.update("INSERT INTO household_occupancies(member_id,occupancy_version) VALUES (?,1)",actor);
        db.update("UPDATE household_accounts SET occupancy_status='ACTIVE',occupancy_version=1 WHERE member_id=?",actor);
        db.update("UPDATE members SET must_change_password=false WHERE id=?",actor);
        var type=NotificationEventV4Decoder.Type.BOOKING_CONFIRMED;
        var e=targeted(type,o.org(),c,new NotificationEventV4Decoder.Booking(1,actor,1L,101001L));
        assertEquals(List.of(membership),ids(e));
        assertTrue(ids(targeted(type,o.org(),c,new NotificationEventV4Decoder.Booking(1,actor,1L,101002L))).isEmpty());
        assertTrue(ids(targeted(type,o.org(),c,new NotificationEventV4Decoder.Booking(1,actor,null,null))).isEmpty());
        db.update("UPDATE household_occupancies SET ended_at=now() WHERE member_id=? AND occupancy_version=1",actor);
        db.update("INSERT INTO household_occupancies(member_id,occupancy_version) VALUES (?,2)",actor);
        db.update("UPDATE household_accounts SET occupancy_version=2 WHERE member_id=?",actor);
        assertTrue(ids(e).isEmpty());
        var current=targeted(type,o.org(),c,new NotificationEventV4Decoder.Booking(1,actor,2L,101001L));
        assertEquals(List.of(membership),ids(current));
        db.update("UPDATE members SET must_change_password=true WHERE id=?",actor);
        assertTrue(ids(current).isEmpty());
    }
    @Test void joinDecisionDoesNotUseExistingMembershipInbox(){
        Owner o=owner("FACTORY");
        assertTrue(ids(targeted(NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED,o.org(),null,
            new NotificationEventV4Decoder.Join(o.member(),"APPROVED"))).isEmpty());
    }
}
