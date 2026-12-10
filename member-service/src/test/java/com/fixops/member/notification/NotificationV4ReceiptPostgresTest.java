package com.fixops.member.notification;

import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4ReceiptPostgresTest {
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
        return new NotificationEventV4Decoder.Event(id,NotificationEventV4Decoder.Type.INVENTORY_REQUESTED,
            java.time.Instant.parse("2026-12-10T00:00:00Z"),2L,3L,null,resource,null,5L,new NotificationEventV4Decoder.Requester(5L));
    }
    @Test void duplicateAndCollision(){
        var id=UUID.randomUUID();var e=event(id,8);
        assertEquals(NotificationV4ReceiptService.Claim.NEW,tx.execute(s->receipts.claim(e)));
        assertEquals(NotificationV4ReceiptService.Claim.DUPLICATE,tx.execute(s->receipts.claim(e)));
        assertThrows(IllegalArgumentException.class,()->tx.execute(s->receipts.claim(event(id,9))));
        assertEquals(NotificationV4ReceiptService.Claim.DUPLICATE,tx.execute(s->receipts.claim(e)));
    }
    @Test void legacyReceiptCannotBeClaimedAsV4(){
        var id=UUID.randomUUID();db.update("INSERT INTO notification_event_receipts(event_id) VALUES (?)",id);
        assertThrows(IllegalArgumentException.class,()->tx.execute(s->receipts.claim(event(id,8))));
        assertNull(db.queryForObject("SELECT schema_version FROM notification_event_receipts WHERE event_id=?",Integer.class,id));
    }
    @Test void rollbackAllowsRedelivery(){
        var e=event(UUID.randomUUID(),8);
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
            assertEquals(NotificationV4ReceiptService.Claim.NEW,receipts.claim(e));
            throw new IllegalStateException("simulated inbox failure");
        }));
        assertEquals(NotificationV4ReceiptService.Claim.NEW,tx.execute(s->receipts.claim(e)));
    }
    @Test void concurrentClaimHasOneWinner() throws Exception{
        var e=event(UUID.randomUUID(),8);
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try{
            Callable<NotificationV4ReceiptService.Claim> task=()->{start.await();return tx.execute(s->receipts.claim(e));};
            var a=pool.submit(task);var b=pool.submit(task);start.countDown();
            var first=a.get(20,TimeUnit.SECONDS);var second=b.get(20,TimeUnit.SECONDS);
            assertNotEquals(first,second);
            assertTrue(first==NotificationV4ReceiptService.Claim.NEW||second==NotificationV4ReceiptService.Claim.NEW);
        }finally{pool.shutdownNow();}
    }
    @Test void fingerprintIncludesSubjectAndNullableScope(){
        var e=event(UUID.randomUUID(),8);
        assertArrayEquals(NotificationV4ReceiptService.fingerprint(e),NotificationV4ReceiptService.fingerprint(event(e.eventId(),8)));
        var changed=new NotificationEventV4Decoder.Event(e.eventId(),e.type(),e.occurredAt(),e.organizationId(),null,e.locationId(),
            e.resourceId(),e.operationId(),e.actorMemberId(),new NotificationEventV4Decoder.Requester(6L));
        assertFalse(java.util.Arrays.equals(NotificationV4ReceiptService.fingerprint(e),NotificationV4ReceiptService.fingerprint(changed)));
    }
    @Test void transactionRequired(){
        var e=event(UUID.randomUUID(),8);
        assertThrows(IllegalStateException.class,()->receipts.claim(e));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM notification_event_receipts WHERE event_id=?",Long.class,e.eventId()));
    }
}
