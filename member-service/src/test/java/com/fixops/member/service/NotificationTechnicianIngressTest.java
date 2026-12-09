package com.fixops.member.service;
import com.fixops.member.notification.NotificationSignals;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class NotificationTechnicianIngressTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final ApplicationEventPublisher signals=mock(ApplicationEventPublisher.class);
    final NotificationIngressService service=new NotificationIngressService(db,signals);
    final NotificationIngressService.Event e=new NotificationIngressService.Event(UUID.randomUUID(),null,10L,20L,30L,40L,50L,null,"WORK_ORDER_ASSIGNED",Instant.now(),60L,70L);
    @Test void targetsAssignedTechnicianOnly(){
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(List.of(Map.of("id",71L,"member_id",70L)));
        when(db.update(contains("'TECHNICIAN'"),eq(e.eventId()),eq(71L),eq(30L),eq(40L),eq(e.eventType()),eq(10L))).thenReturn(1);
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verify(signals).publishEvent(new NotificationSignals.Changed(70L));
        verify(db,never()).queryForList(contains("om.role='USER'"),any(),any(),any());
    }
    @Test void ineligibleRecipientGetsNoNotification(){
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(List.of());
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verifyNoInteractions(signals);
    }
    @Test void duplicateSkipsDelivery(){
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verify(db).update(contains("notification_event_receipts"),eq(e.eventId()));
        verifyNoMoreInteractions(db);
        verifyNoInteractions(signals);
    }
    @Test void householdAssignmentTargetsOnlyAssignedTechnician(){
        var household=new NotificationIngressService.Event(UUID.randomUUID(),null,10L,20L,30L,40L,50L,6L,"WORK_ORDER_ASSIGNED",Instant.now(),60L,70L,41L);
        when(db.update(contains("notification_event_receipts"),eq(household.eventId()))).thenReturn(1);
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(List.of(Map.of("id",71L,"member_id",70L)));
        when(db.update(contains("'TECHNICIAN'"),eq(household.eventId()),eq(71L),eq(30L),eq(40L),eq(household.eventType()),eq(10L))).thenReturn(1);
        assertEquals("ACCEPTED",service.receiveBroker(household));
        verify(signals).publishEvent(new NotificationSignals.Changed(70L));
        verifyNoMoreInteractions(signals);
    }
}
