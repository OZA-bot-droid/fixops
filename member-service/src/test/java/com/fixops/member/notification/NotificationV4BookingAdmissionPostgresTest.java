package com.fixops.member.notification;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import static org.junit.jupiter.api.Assertions.*;
class NotificationV4BookingAdmissionPostgresTest extends NotificationV4RecipientPolicyPostgresTest {
    @Test void personalBookingIsCandidateButNotLegacyVisible(){
        var owner=owner("FACTORY");
        long id=db.queryForObject("""
            INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,location_id,event_type,resource_id,schema_version,source_service,resource_type)
            VALUES (?,?,'ADMIN',4,'BOOKING_CONFIRMED',5,4,'WORKORDER','BOOKING') RETURNING id
            """,Long.class,UUID.randomUUID(),owner.membership());
        assertEquals(1L,db.queryForObject("SELECT count(*) FROM candidate_notification_v4_visibility WHERE id=?",Long.class,id));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM visible_member_notifications WHERE id=?",Long.class,id));
        assertThrows(DataIntegrityViolationException.class,()->db.update("""
            INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,location_id,event_type,resource_id,schema_version,source_service,resource_type,operation_id)
            VALUES (?,?,'ADMIN',4,'BOOKING_CONFIRMED',5,4,'WORKORDER','BOOKING',?)
            """,UUID.randomUUID(),owner.membership(),UUID.randomUUID()));
    }
}
