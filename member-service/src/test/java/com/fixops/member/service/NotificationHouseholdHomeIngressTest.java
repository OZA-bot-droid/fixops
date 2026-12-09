package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class NotificationHouseholdHomeIngressTest {
 final JdbcTemplate db=mock(JdbcTemplate.class);
 final ApplicationEventPublisher signals=mock(ApplicationEventPublisher.class);
 final NotificationIngressService service=new NotificationIngressService(db,signals);
 final NotificationIngressService.Event e=new NotificationIngressService.Event(UUID.randomUUID(),1L,2L,3L,4L,90L,5L,6L,"WORK_ORDER_COMPLETED",Instant.now(),null,null,50L);
 @Test void commonAreaUsesHomeForRecipientAndTargetForNotification(){
  when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
  when(db.queryForList(contains("from household_accounts h"),eq(5L),eq(3L),eq(4L),eq(50L),eq(6L))).thenReturn(List.of(Map.of("id",7L)));
  assertEquals("ACCEPTED",service.receiveBroker(e));
  verify(db).update(contains("recipient_home_location_id"),eq(e.eventId()),eq(7L),eq(4L),eq(90L),eq(e.eventType()),eq(1L),eq(6L),eq(50L));
  verifyNoInteractions(signals);
 }
 @Test void staleOccupancyDoesNotInsert(){
  when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
  when(db.queryForList(contains("from household_accounts h"),eq(5L),eq(3L),eq(4L),eq(50L),eq(6L))).thenReturn(List.of());
  assertEquals("ACCEPTED",service.receiveBroker(e));
  verify(db,never()).update(contains("recipient_home_location_id"),any(),any(),any(),any(),any(),any(),any(),any());
  verifyNoInteractions(signals);
 }
 @Test void missingHomeFailsBeforeDb(){
  var invalid=new NotificationIngressService.Event(UUID.randomUUID(),1L,2L,3L,4L,90L,5L,6L,"WORK_ORDER_COMPLETED",Instant.now());
  assertThrows(IllegalArgumentException.class,()->service.receiveBroker(invalid));
  verifyNoInteractions(db,signals);
 }
 @Test void householdReportNotifiesResidentAndScopedAdmin(){
  var reported=new NotificationIngressService.Event(UUID.randomUUID(),1L,null,3L,4L,90L,5L,6L,"WORK_ORDER_REPORTED",Instant.now(),null,null,50L);
  when(db.update(contains("notification_event_receipts"),eq(reported.eventId()))).thenReturn(1);
  when(db.queryForList(contains("from household_accounts h"),eq(5L),eq(3L),eq(4L),eq(50L),eq(6L))).thenReturn(List.of(Map.of("id",7L)));
  when(db.queryForList(contains("om.role='ADMIN'"),eq(3L),eq(4L),eq(4L),eq(4L))).thenReturn(List.of(Map.of("id",8L,"member_id",9L)));
  when(db.update(contains("recipient_home_location_id"),eq(reported.eventId()),eq(7L),eq(4L),eq(90L),eq(reported.eventType()),eq(1L),eq(6L),eq(50L))).thenReturn(1);
  when(db.update(contains("values (?,?,'ADMIN'"),eq(reported.eventId()),eq(8L),eq(4L),eq(90L),eq(reported.eventType()),eq(1L))).thenReturn(1);
  assertEquals("ACCEPTED",service.receiveBroker(reported));
  verify(signals).publishEvent(new com.fixops.member.notification.NotificationSignals.Changed(5L,6L));
  verify(signals).publishEvent(new com.fixops.member.notification.NotificationSignals.Changed(9L));
 }
 @Test void staleHouseholdReportStillNotifiesScopedAdminButNotNewOccupant(){
  var reported=new NotificationIngressService.Event(UUID.randomUUID(),1L,null,3L,4L,90L,5L,6L,"WORK_ORDER_REPORTED",Instant.now(),null,null,50L);
  when(db.update(contains("notification_event_receipts"),eq(reported.eventId()))).thenReturn(1);
  when(db.queryForList(contains("from household_accounts h"),eq(5L),eq(3L),eq(4L),eq(50L),eq(6L))).thenReturn(List.of());
  when(db.queryForList(contains("om.role='ADMIN'"),eq(3L),eq(4L),eq(4L),eq(4L))).thenReturn(List.of(Map.of("id",8L,"member_id",9L)));
  when(db.update(contains("values (?,?,'ADMIN'"),eq(reported.eventId()),eq(8L),eq(4L),eq(90L),eq(reported.eventType()),eq(1L))).thenReturn(1);
  assertEquals("ACCEPTED",service.receiveBroker(reported));
  verify(signals).publishEvent(new com.fixops.member.notification.NotificationSignals.Changed(9L));
  verifyNoMoreInteractions(signals);
 }
}
