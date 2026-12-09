package com.fixops.workorder.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NotificationEventHomeTest {
 @Test void householdReportUsesV3AndDistinctHome(){
  var e=new NotificationEvent(UUID.randomUUID(),1L,2L,3L,4L,5L,6L,7L,"WORK_ORDER_COMPLETED",Instant.now(),null,null,8L);
  assertEquals(3,e.payload().get("schemaVersion"));
  assertEquals(8L,e.payload().get("reporterHomeLocationId"));
  assertEquals(5L,e.payload().get("locationId"));
 }
 @Test void householdAssignmentUsesV3WithAssignmentIdentity(){
  var e=new NotificationEvent(UUID.randomUUID(),null,2L,3L,4L,5L,6L,7L,"WORK_ORDER_ASSIGNED",Instant.now(),9L,10L,8L);
  assertEquals(3,e.payload().get("schemaVersion"));
  assertEquals(10L,e.payload().get("assignedTechnicianId"));
 }
 @Test void missingHomeRejected(){
  var e=new NotificationEvent(UUID.randomUUID(),1L,2L,3L,4L,5L,6L,7L,"WORK_ORDER_COMPLETED",Instant.now());
  assertThrows(IllegalArgumentException.class,e::payload);
 }
 @Test void personalV1AndV2Unchanged(){
  var v1=new NotificationEvent(UUID.randomUUID(),1L,2L,3L,4L,5L,6L,null,"WORK_ORDER_COMPLETED",Instant.now());
  var v2=new NotificationEvent(UUID.randomUUID(),null,2L,3L,4L,5L,6L,null,"WORK_ORDER_ASSIGNED",Instant.now(),9L,10L);
  assertEquals(1,v1.payload().get("schemaVersion"));
  assertEquals(2,v2.payload().get("schemaVersion"));
  assertFalse(v1.payload().containsKey("reporterHomeLocationId"));
  assertFalse(v2.payload().containsKey("reporterHomeLocationId"));
 }
}
