package com.fixops.member.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4RecipientPolicyPostgresTest {
    static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    static JdbcTemplate db;
    static TransactionTemplate tx;
    static NotificationV4RecipientPolicy policy;
    static int seq;
    record Owner(long org,long member,long membership){}
    @BeforeAll static void start(){
        postgres.start();
        var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        db=new JdbcTemplate(ds);
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        policy=new NotificationV4RecipientPolicy(db);
    }
    @AfterAll static void stop(){postgres.stop();}
    long member(){
        return db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified) VALUES (?,'fixture','Fixture',true) RETURNING id",Long.class,"notify-v4-"+(++seq)+"@example.test");
    }
    Owner owner(String kind){
        return tx.execute(status->{
            long actor=member();
            long org=db.queryForObject("INSERT INTO organizations(applicant_id,name,kind,status) VALUES (?,'Fixture',?,'PENDING_APPROVAL') RETURNING id",Long.class,actor,kind);
            long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,org,actor);
            db.update("UPDATE organizations SET status='ACTIVE' WHERE id=?",org);
            return new Owner(org,actor,membership);
        });
    }
    long complex(Owner o){
        long id=db.queryForObject("INSERT INTO apartment_complexes(display_name,road_address,verification_status) VALUES ('Fixture',?,'VERIFIED') RETURNING id",Long.class,"Notification fixture "+(++seq));
        db.update("INSERT INTO complex_managements(complex_id,organization_id,status,requested_by,started_at) VALUES (?,?,'ACTIVE',?,now())",id,o.org(),o.member());
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'ADMIN','ACTIVE')",o.membership(),id);
        return id;
    }
    NotificationEventV4Decoder.Event event(NotificationEventV4Decoder.Type type,long org,Long complex){
        NotificationEventV4Decoder.Subject subject=type==NotificationEventV4Decoder.Type.ASSET_REGISTERED
            ?new NotificationEventV4Decoder.Empty():new NotificationEventV4Decoder.Requester(1);
        return new NotificationEventV4Decoder.Event(UUID.randomUUID(),type,Instant.EPOCH,org,complex,null,1,null,null,subject);
    }
    List<Long> recipients(NotificationEventV4Decoder.Type type,long org,Long complex){
        return policy.staffCandidates(event(type,org,complex)).stream().map(NotificationV4RecipientPolicy.Recipient::membershipId).toList();
    }
    @Test void assetStaffRequireExactLiveComplex(){
        Owner o=owner("BUILDING");long c=complex(o);long other=complex(o);
        long tech=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN') RETURNING id",Long.class,o.org(),member());
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'TECHNICIAN','ACTIVE')",tech,c);
        var type=NotificationEventV4Decoder.Type.ASSET_REGISTERED;
        assertEquals(java.util.Set.of(o.membership(),tech),java.util.Set.copyOf(recipients(type,o.org(),c)));
        assertEquals(List.of(o.membership()),recipients(type,o.org(),other));
        assertTrue(recipients(type,o.org(),null).isEmpty());
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",tech,c);
        assertEquals(List.of(o.membership()),recipients(type,o.org(),c));
    }
    @Test void inventoryUsesOrganizationPermissionAndRejectsForeignComplex(){
        Owner o=owner("BUILDING");long c=complex(o);Owner foreign=owner("BUILDING");long other=complex(foreign);
        var type=NotificationEventV4Decoder.Type.INVENTORY_REQUESTED;
        assertEquals(List.of(o.membership()),recipients(type,o.org(),null));
        assertEquals(List.of(o.membership()),recipients(type,o.org(),c));
        assertTrue(recipients(type,o.org(),other).isEmpty());
        db.update("UPDATE members SET email_verified=false WHERE id=?",o.member());
        assertTrue(recipients(type,o.org(),null).isEmpty());
    }
    @Test void factoryScopeAndUnsupportedEventsFailClosed(){
        Owner o=owner("FACTORY");
        for(var type:List.of(NotificationEventV4Decoder.Type.ASSET_REGISTERED,NotificationEventV4Decoder.Type.INVENTORY_REQUESTED)){
            assertEquals(List.of(o.membership()),recipients(type,o.org(),null));
            assertTrue(recipients(type,o.org(),999L).isEmpty());
        }
        assertTrue(recipients(NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED,o.org(),null).isEmpty());
    }
}
