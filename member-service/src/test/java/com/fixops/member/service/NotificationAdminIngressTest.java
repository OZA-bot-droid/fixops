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

class NotificationAdminIngressTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final ApplicationEventPublisher signals=mock(ApplicationEventPublisher.class);
    final NotificationIngressService service=new NotificationIngressService(db,signals);
    NotificationIngressService.Event event(String type,Long version,Long complex){
        return new NotificationIngressService.Event(UUID.randomUUID(),10L,null,20L,complex,40L,50L,version,type,Instant.now());
    }
    @Test void newReportNotifiesEachEligibleAdmin(){
        var e=event("WORK_ORDER_REPORTED",null,30L);
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
        when(db.queryForList(contains("om.role='USER'"),eq(50L),eq(20L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("om.role='ADMIN'"),eq(20L),eq(30L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",61L,"member_id",71L),Map.of("id",62L,"member_id",72L)));
        when(db.update(contains("values (?,?,'ADMIN'"),eq(e.eventId()),any(),eq(30L),eq(40L),eq(e.eventType()),eq(10L))).thenReturn(1);
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verify(db).queryForList(contains("g.permission_code='REPORT_READ'"),eq(20L),eq(30L),eq(30L),eq(30L));
        verify(signals).publishEvent(new NotificationSignals.Changed(71L));
        verify(signals).publishEvent(new NotificationSignals.Changed(72L));
        verify(signals,never()).publishEvent(new NotificationSignals.Changed(50L));
        verify(db).queryForList(contains("and o.kind='FACTORY' and cast(? as bigint) is null"),eq(50L),eq(20L),eq(30L));
    }
    @Test void duplicateReceiptSkipsFanout(){
        var e=event("WORK_ORDER_REPORTED",null,30L);
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(0);
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verifyNoInteractions(signals);
        verify(db).update(contains("notification_event_receipts"),eq(e.eventId()));
        verifyNoMoreInteractions(db);
    }
    @Test void assignmentDoesNotNotifyAdmins(){
        var e=event("WORK_ORDER_ASSIGNED",null,null);
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
        when(db.queryForList(contains("om.role='USER'"),eq(50L),eq(20L),isNull())).thenReturn(List.of());
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verify(db,never()).queryForList(contains("om.role='ADMIN'"),any(),any(),any(),any());
        verifyNoInteractions(signals);
    }
    @Test void factoryReporterStillReceivesPersonalNotification(){
        var e=event("WORK_ORDER_COMPLETED",null,null);
        when(db.update(contains("notification_event_receipts"),eq(e.eventId()))).thenReturn(1);
        when(db.queryForList(contains("and o.kind='FACTORY' and cast(? as bigint) is null"),eq(50L),eq(20L),isNull()))
            .thenReturn(List.of(Map.of("id",51L,"role","USER","member_id",50L)));
        when(db.update(contains("VALUES (?,?,?,?,?,?,?)"),eq(e.eventId()),eq(51L),eq("USER"),isNull(),eq(40L),eq(e.eventType()),eq(10L))).thenReturn(1);
        assertEquals("ACCEPTED",service.receiveBroker(e));
        verify(signals).publishEvent(new NotificationSignals.Changed(50L));
    }
}
