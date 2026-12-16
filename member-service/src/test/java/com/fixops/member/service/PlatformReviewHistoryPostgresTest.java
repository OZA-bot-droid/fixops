package com.fixops.member.service;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class PlatformReviewHistoryPostgresTest {
    static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    static DriverManagerDataSource ds;
    static JdbcTemplate db;
    static TransactionTemplate tx;
    @BeforeAll static void start() {
        postgres.start();
        ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).target("44").load().migrate();
        db=new JdbcTemplate(ds); tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    @AfterAll static void stop(){postgres.stop();}
    long member(String name,boolean admin){return db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified,platform_admin) VALUES (?,'fixture',?,true,?) RETURNING id",Long.class,UUID.randomUUID()+"@example.test",name,admin);}
    long org(long actor,String name,String kind){return db.queryForObject("INSERT INTO organizations(applicant_id,name,kind,status) VALUES (?,?,?,'PENDING_APPROVAL') RETURNING id",Long.class,actor,name,kind);}
    long management(long actor,long org,String name){
        long complex=db.queryForObject("INSERT INTO apartment_complexes(display_name,road_address,verification_status) VALUES (?,?,'MANUAL_REVIEW') RETURNING id",Long.class,name,UUID.randomUUID().toString());
        return db.queryForObject("INSERT INTO complex_managements(complex_id,organization_id,status,requested_by) VALUES (?,?,'PENDING_APPROVAL',?) RETURNING id",Long.class,complex,org,actor);
    }
    void approveManagement(long id,long reviewer,String reason){
        db.update("UPDATE apartment_complexes SET verification_status='VERIFIED' WHERE id=(SELECT complex_id FROM complex_managements WHERE id=?)",id);
        db.update("UPDATE complex_managements SET status='ACTIVE',started_at=now(),reviewed_by=?,reviewed_at=now(),review_reason=? WHERE id=?",reviewer,reason,id);
    }
    void endManagement(long id,long reviewer){db.update("UPDATE complex_managements SET status='ENDED',ended_at=now(),reviewed_by=?,reviewed_at=now(),review_reason='later decision' WHERE id=?",reviewer,id);}
    Map<String,Object> snapshot(String type,long id){return db.queryForMap("SELECT * FROM platform_review_history WHERE review_type=? AND request_id=?",type,id);}
    @Test void backfillAndNewReviewsPreserveOriginalDecisionAndTransactions(){
        long admin=member("First reviewer",true), second=member("Second reviewer",true), applicant=member("Original applicant",false);
        long legacy=org(applicant,"Legacy org","BUILDING"), ended=management(applicant,legacy,"Legacy complex");
        approveManagement(ended,admin,"original legacy reason");endManagement(ended,second);
        db.update("UPDATE organizations SET status='REJECTED',reviewed_by=?,reviewed_at=now(),review_reason='legacy rejection' WHERE id=?",second,legacy);
        Flyway.configure().dataSource(ds).target("45").load().migrate();
        var old=snapshot("COMPLEX",ended);
        assertEquals("UNKNOWN",old.get("review_result"));assertEquals("LEGACY_ENDED",old.get("source"));
        assertNull(old.get("reviewer_name"));assertNull(old.get("review_reason"));assertNull(old.get("reviewed_at"));
        assertEquals("LEGACY",snapshot("ORGANIZATION",legacy).get("source"));
        long fresh=org(applicant,"Fresh org","BUILDING"), current=management(applicant,fresh,"Fresh complex");
        approveManagement(current,admin,"first review");
        db.update("UPDATE members SET display_name='Renamed reviewer' WHERE id=?",admin);
        endManagement(current,second);
        var saved=snapshot("COMPLEX",current);
        assertEquals("ACTIVE",saved.get("review_result"));assertEquals("First reviewer",saved.get("reviewer_name"));
        assertEquals("first review",saved.get("review_reason"));assertEquals("CAPTURED",saved.get("source"));
        long rolled=management(applicant,fresh,"Rollback complex");
        tx.executeWithoutResult(s->{approveManagement(rolled,admin,"rollback");s.setRollbackOnly();});
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM platform_review_history WHERE review_type='COMPLEX' AND request_id=?",Long.class,rolled));
        assertEquals("PENDING_APPROVAL",db.queryForObject("SELECT status FROM complex_managements WHERE id=?",String.class,rolled));
        db.update("UPDATE complex_managements SET status='REJECTED',reviewed_by=?,reviewed_at=now(),review_reason='rejected' WHERE id=?",second,rolled);
        assertEquals("REJECTED",snapshot("COMPLEX",rolled).get("review_result"));
        db.update("UPDATE organizations SET status='REJECTED',reviewed_by=?,reviewed_at=now(),review_reason='new rejection' WHERE id=?",second,fresh);
        assertEquals("CAPTURED",snapshot("ORGANIZATION",fresh).get("source"));
        assertEquals(1L,db.queryForObject("SELECT count(*) FROM organization_notification_outbox WHERE organization_id=? AND event_type='ORGANIZATION_REJECTED'",Long.class,fresh));
        var service=new PlatformReviewHistoryService(db);
        assertThrows(ResponseStatusException.class,()->service.read(applicant,"COMPLEX","ALL","",0,0,20));
        var page=service.read(second,"COMPLEX","ACTIVE","Fresh complex",0,0,20);
        assertEquals(1,((List<?>)page.get("items")).size());
        assertEquals(false,page.get("hasNext"));
    }
}
