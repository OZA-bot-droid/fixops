package com.fixops.member.notification;

import java.time.Instant;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4PersistencePostgresTest {
    static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    static JdbcTemplate db;
    static TransactionTemplate tx;
    static int seq;
    record Owner(long org,long member,long membership){}
    @BeforeAll static void start(){
        postgres.start();
        var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        // Historical V34 closed-gate regression fixture; V37 is covered separately.
        Flyway.configure().dataSource(ds).target("36").load().migrate();
        db=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    @AfterAll static void stop(){postgres.stop();}
    Owner owner(){
        return tx.execute(s->{
            long member=db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified) VALUES (?,'fixture','Fixture',true) RETURNING id",Long.class,"v4-persist-"+(++seq)+"@example.test");
            long org=db.queryForObject("INSERT INTO organizations(applicant_id,name,kind,status) VALUES (?,'Fixture','FACTORY','PENDING_APPROVAL') RETURNING id",Long.class,member);
            long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,org,member);
            db.update("UPDATE organizations SET status='ACTIVE' WHERE id=?",org);
            return new Owner(org,member,membership);
        });
    }
    NotificationEventV4Decoder.Event event(Owner o){
        return new NotificationEventV4Decoder.Event(UUID.randomUUID(),NotificationEventV4Decoder.Type.ASSET_REGISTERED,
            Instant.EPOCH,o.org(),null,4L,5L,null,o.member(),new NotificationEventV4Decoder.Empty());
    }
    NotificationV4Persistence persistence(List<NotificationSignals.Changed> committed){
        ApplicationEventPublisher publisher=event->{
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            var signal=(NotificationSignals.Changed)event;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){committed.add(signal);}
            });
        };
        return new NotificationV4Persistence(db,new NotificationV4ReceiptService(db),
            new NotificationV4RecipientPolicy(db),new NotificationV4PersonalRecipientPolicy(db),publisher);
    }
    long count(String table,UUID event){
        return db.queryForObject("select count(*) from "+table+" where event_id=?",Long.class,event);
    }
    @Test void closedAdmissionRollsBackReceiptAndNotification(){
        var o=owner();var e=event(o);var committed=new ArrayList<NotificationSignals.Changed>();
        var persistence=persistence(committed);
        assertThrows(DataIntegrityViolationException.class,()->tx.executeWithoutResult(s->persistence.persistVerified(e)));
        assertEquals(0L,count("notification_event_receipts",e.eventId()));
        assertEquals(0L,count("member_notifications",e.eventId()));
        assertTrue(committed.isEmpty());
    }
    @Test void duplicateReceiptWithNoEligibleRecipientCommitsOnceWithoutSignal(){
        var o=owner();var e=event(o);var committed=new ArrayList<NotificationSignals.Changed>();
        db.update("UPDATE members SET email_verified=false WHERE id=?",o.member());
        var persistence=persistence(committed);
        tx.executeWithoutResult(s->persistence.persistVerified(e));
        tx.executeWithoutResult(s->persistence.persistVerified(e));
        assertEquals(1L,count("notification_event_receipts",e.eventId()));
        assertEquals(0L,count("member_notifications",e.eventId()));
        assertTrue(committed.isEmpty());
    }
    @Test void stagedInsertAndDuplicateAreAtomicInDisposableDatabase(){
        var o=owner();var e=event(o);var committed=new ArrayList<NotificationSignals.Changed>();
        // This container is disposable. Temporarily remove only the V4 write gate,
        // never the live visibility filter. Restore it after deleting the test row.
        db.execute("ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed");
        try{
            var persistence=persistence(committed);
            tx.executeWithoutResult(s->{
                persistence.persistVerified(e);
                assertTrue(committed.isEmpty());
                assertEquals(1L,count("member_notifications",e.eventId()));
            });
            tx.executeWithoutResult(s->persistence.persistVerified(e));
            assertEquals(1L,count("notification_event_receipts",e.eventId()));
            assertEquals(1L,count("member_notifications",e.eventId()));
            assertEquals(List.of(new NotificationSignals.Changed(o.member())),committed);
            assertEquals(0L,count("visible_member_notifications",e.eventId()));
        }finally{
            db.update("DELETE FROM member_notifications WHERE event_id=?",e.eventId());
            db.update("DELETE FROM notification_event_receipts WHERE event_id=?",e.eventId());
            db.execute("ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_v4_admission_closed CHECK (schema_version IS NULL)");
        }
    }
}
