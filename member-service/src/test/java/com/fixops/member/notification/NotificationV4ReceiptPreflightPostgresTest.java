package com.fixops.member.notification;

import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4ReceiptPreflightPostgresTest {
    static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    static JdbcTemplate db;
    static TransactionTemplate tx;
    static NotificationV4ReceiptService receipts;
    @BeforeAll static void start(){
        postgres.start();
        var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        db=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        receipts=new NotificationV4ReceiptService(db);
    }
    @AfterAll static void stop(){postgres.stop();}
    NotificationEventV4Decoder.Event event(UUID id,long resource){
        return new NotificationEventV4Decoder.Event(id,NotificationEventV4Decoder.Type.ASSET_REGISTERED,
            Instant.EPOCH,2L,3L,4L,resource,null,5L,new NotificationEventV4Decoder.Empty());
    }
    @Test void preflightNeverClaimsAndOnlyAcceptsMatchingCommittedReceipt(){
        var id=UUID.randomUUID();var e=event(id,8);
        assertFalse(receipts.alreadyProcessed(e));
        assertEquals(0L,db.queryForObject("select count(*) from notification_event_receipts where event_id=?",Long.class,id));
        assertEquals(NotificationV4ReceiptService.Claim.NEW,tx.execute(s->receipts.claim(e)));
        assertTrue(receipts.alreadyProcessed(e));
        assertThrows(IllegalArgumentException.class,()->receipts.alreadyProcessed(event(id,9)));
    }
    @Test void rolledBackReceiptIsNeverAccepted(){
        var e=event(UUID.randomUUID(),8);
        tx.executeWithoutResult(s->{receipts.claim(e);s.setRollbackOnly();});
        assertFalse(receipts.alreadyProcessed(e));
    }
    @Test void legacyUuidCollisionIsRejected(){
        var id=UUID.randomUUID();db.update("insert into notification_event_receipts(event_id) values (?)",id);
        assertThrows(IllegalArgumentException.class,()->receipts.alreadyProcessed(event(id,8)));
    }
}
