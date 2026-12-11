package com.fixops.member.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NotificationV4BookingProofTest {
    final UUID id=UUID.randomUUID();
    NotificationEventV4Decoder.Event event(Long actor,UUID operation,Long occupancy,Long home){
        return new NotificationEventV4Decoder.Event(id,NotificationEventV4Decoder.Type.BOOKING_CONFIRMED,
            Instant.EPOCH,2L,3L,4L,7L,operation,actor,new NotificationEventV4Decoder.Booking(8L,5L,occupancy,home));
    }
    @Test void exactImmutableProofAndHouseholdExclusion(){
        var proof=NotificationSourceVerificationClient.proofRequest(event(null,null,null,null));
        assertEquals(id.toString(),proof.get("eventId"));
        assertEquals(Instant.EPOCH.toString(),proof.get("occurredAt"));
        assertEquals(8L,proof.get("workOrderId"));
        assertEquals(5L,proof.get("requesterMemberId"));
        assertNull(NotificationSourceVerificationClient.proofRequest(event(5L,null,null,null)));
        assertNull(NotificationSourceVerificationClient.proofRequest(event(null,UUID.randomUUID(),null,null)));
        assertNull(NotificationSourceVerificationClient.proofRequest(event(null,null,1L,4L)));
    }
    @Test void admissionFailsClosed(){
        String key="x".repeat(64),authz="y".repeat(64);
        assertThrows(IllegalStateException.class,()->new NotificationV4BookingAdmission(false,true,key,authz));
        assertThrows(IllegalStateException.class,()->new NotificationV4BookingAdmission(true,false,key,authz));
        assertThrows(IllegalStateException.class,()->new NotificationV4BookingAdmission(true,true,"",authz));
        assertThrows(IllegalStateException.class,()->new NotificationV4BookingAdmission(true,true,key,"REPLACE_"+authz));
        assertEquals("notification.v4.workorder.booking-confirmed",new NotificationV4BookingAdmission(true,true,key,authz).bookingNotificationV4Binding().getRoutingKey());
    }
}
