package com.fixops.workorder.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class BookingNotificationPayloadTest {
 @Test void payloadMatchesContract(){
  var id=UUID.randomUUID();
  var e=new BookingNotificationPayload.Event(id,5,6,7,8L,9,10,Instant.EPOCH);
  var n=new ObjectMapper().readTree(e.body());
  assertEquals(13,n.size());assertEquals(id.toString(),n.get("eventId").asText());
  assertEquals("BOOKING_CONFIRMED",n.get("eventType").asText());
  assertEquals("8",n.get("complexId").asText());assertEquals("5",n.get("resourceId").asText());
  assertEquals("6",n.get("subject").get("workOrderId").asText());
  assertEquals("10",n.get("subject").get("requesterMemberId").asText());
  assertTrue(n.get("subject").get("requesterOccupancyVersion").isNull());
  assertTrue(n.get("subject").get("requesterHomeLocationId").isNull());
 }
 @Test void invalidScopeRejected(){assertThrows(IllegalArgumentException.class,()->new BookingNotificationPayload.Event(UUID.randomUUID(),0,6,7,null,9,10,Instant.EPOCH));}
}
