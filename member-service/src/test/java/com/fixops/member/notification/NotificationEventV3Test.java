package com.fixops.member.notification;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
class NotificationEventV3Test {
 final ObjectMapper json=new ObjectMapper();
 Message event(int version,String report,String work,String occupancy,String extra,String type){
  String id=UUID.randomUUID().toString();
  var p=new MessageProperties();
  p.setMessageId(id);p.setContentType("application/json");p.setReceivedExchange("fixops.events");
  p.setReceivedRoutingKey(type.equals("WORK_ORDER_ASSIGNED")?"workorder.assigned":"workorder.reported");
  String body="""
   {"schemaVersion":%d,"eventId":"%s","reportId":%s,"workOrderId":%s,"organizationId":2,"complexId":3,"locationId":4,"reporterMemberId":5,"reporterOccupancyVersion":%s,"eventType":"%s","occurredAt":"2026-12-08T00:00:00Z"%s}
   """.formatted(version,id,report,work,occupancy,type,extra);
  return new Message(body.getBytes(StandardCharsets.UTF_8),p);
 }
 @Test void householdReportSeparatesHomeAndTarget(){
  var e=NotificationEventDecoder.decode(json,event(3,"1","null","2",",\"reporterHomeLocationId\":9","WORK_ORDER_REPORTED"));
  assertEquals(9L,e.reporterHomeLocationId());assertEquals(4L,e.locationId());assertEquals(2L,e.reporterOccupancyVersion());
 }
 @Test void householdAssignmentCarriesExactTarget(){
  var e=NotificationEventDecoder.decode(json,event(3,"null","6","2",",\"reporterHomeLocationId\":9,\"assignmentHistoryId\":10,\"assignedTechnicianId\":11","WORK_ORDER_ASSIGNED"));
  assertEquals(11L,e.assignedTechnicianId());assertEquals(10L,e.assignmentHistoryId());assertEquals(9L,e.reporterHomeLocationId());
 }
 @Test void rejectMissingHomeAndLegacyHousehold(){
  assertThrows(IllegalArgumentException.class,()->NotificationEventDecoder.decode(json,event(3,"1","null","2","","WORK_ORDER_REPORTED")));
  assertThrows(IllegalArgumentException.class,()->NotificationEventDecoder.decode(json,event(1,"1","null","2","","WORK_ORDER_REPORTED")));
 }
 @Test void rejectPersonalV3AndInvalidHome(){
  assertThrows(IllegalArgumentException.class,()->NotificationEventDecoder.decode(json,event(3,"1","null","null",",\"reporterHomeLocationId\":9","WORK_ORDER_REPORTED")));
  assertThrows(IllegalArgumentException.class,()->NotificationEventDecoder.decode(json,event(3,"1","null","2",",\"reporterHomeLocationId\":0","WORK_ORDER_REPORTED")));
 }
}
