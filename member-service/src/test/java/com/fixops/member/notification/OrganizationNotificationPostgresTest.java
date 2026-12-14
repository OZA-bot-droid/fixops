package com.fixops.member.notification;

import com.fixops.member.service.AuthSessionCache;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrganizationNotificationPostgresTest {
    static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    static JdbcTemplate db;static TransactionTemplate tx;
    @BeforeAll static void start(){
        postgres.start();var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).target("43").load().migrate();
        db=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    @AfterAll static void stop(){postgres.stop();}
    long member(boolean platform){return db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified,platform_admin) VALUES (?,'fixture','Fixture',true,?) RETURNING id",Long.class,UUID.randomUUID()+"@example.test",platform);}
    long org(long applicant){return db.queryForObject("INSERT INTO organizations(applicant_id,name,kind,status) VALUES (?,'Fixture','FACTORY','PENDING_APPROVAL') RETURNING id",Long.class,applicant);}
    NotificationEventV4Decoder.Event event(long org,String type){return db.queryForObject("SELECT event_id,organization_id,actor_member_id,occurred_at FROM organization_notification_outbox WHERE organization_id=? AND event_type=?",(r,i)->new NotificationEventV4Decoder.Event(r.getObject(1,UUID.class),NotificationEventV4Decoder.Type.valueOf(type),r.getTimestamp(4).toInstant(),r.getLong(2),null,null,r.getLong(2),null,r.getLong(3),new NotificationEventV4Decoder.Empty()),org,type);}
    List<Long> recipients(UUID event){return db.queryForList("SELECT recipient_member_id FROM organization_notifications WHERE event_id=? ORDER BY recipient_member_id",Long.class,event);}
    @Test void requestAndDecisionsAreAtomicAndRecipientScoped(){
        long platform=member(true),applicant=member(false),other=member(false),rejected=member(false);
        var signals=mock(ApplicationEventPublisher.class);
        var inbox=new OrganizationNotificationInbox(db,new NotificationV4ReceiptService(db),signals,mock(AuthSessionCache.class),true);
        long org=org(applicant);var request=event(org,"ORGANIZATION_REQUESTED");
        tx.executeWithoutResult(s->inbox.receive(request));tx.executeWithoutResult(s->inbox.receive(request));
        assertTrue(recipients(request.eventId()).contains(platform));assertFalse(recipients(request.eventId()).contains(applicant));assertFalse(recipients(request.eventId()).contains(other));
        assertEquals(1,Collections.frequency(recipients(request.eventId()),platform));
        tx.executeWithoutResult(s->{
            db.update("INSERT INTO organization_members(organization_id,member_id,role,status) VALUES (?,?,'ADMIN','ACTIVE')",org,applicant);
            db.update("UPDATE organizations SET status='ACTIVE',reviewed_by=?,reviewed_at=now() WHERE id=?",platform,org);
        });
        var approval=event(org,"ORGANIZATION_APPROVED");tx.executeWithoutResult(s->inbox.receive(approval));assertEquals(List.of(applicant),recipients(approval.eventId()));
        long org2=org(rejected);db.update("UPDATE organizations SET status='REJECTED',reviewed_by=?,reviewed_at=now(),review_reason='fixture' WHERE id=?",platform,org2);
        var rejection=event(org2,"ORGANIZATION_REJECTED");tx.executeWithoutResult(s->inbox.receive(rejection));assertEquals(List.of(rejected),recipients(rejection.eventId()));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM organization_members WHERE member_id=?",Long.class,rejected));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname='trg_member_join_notification' AND NOT tgisinternal",Long.class));
        var forged=new NotificationEventV4Decoder.Event(UUID.randomUUID(),approval.type(),approval.occurredAt(),org,null,null,org,null,platform,new NotificationEventV4Decoder.Empty());
        assertThrows(IllegalArgumentException.class,()->tx.executeWithoutResult(s->inbox.receive(forged)));
        assertEquals(List.of(),recipients(forged.eventId()));
    }
}
