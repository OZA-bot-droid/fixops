package com.fixops.workorder.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HouseholdBookingNotificationPayloadTest {
    @Test void preservesBigintAndOccupancyIdentity(){
        var e=new BookingNotificationPayload.Event(UUID.randomUUID(),1,2,3,4L,5,6,Instant.EPOCH,9007199254740993L,5L);
        assertTrue(e.body().contains("\"requesterOccupancyVersion\":\"9007199254740993\""));
        assertTrue(e.body().contains("\"requesterHomeLocationId\":\"5\""));
        assertEquals("notification.v4.workorder.booking-confirmed",e.route());
    }
    @Test void deniesMismatchedHomeOrMissingVersion(){
        assertThrows(IllegalArgumentException.class,()->new BookingNotificationPayload.Event(UUID.randomUUID(),1,2,3,4L,5,6,Instant.EPOCH,1L,7L));
        assertThrows(IllegalArgumentException.class,()->new BookingNotificationPayload.Event(UUID.randomUUID(),1,2,3,4L,5,6,Instant.EPOCH,1L,null));
    }
}
