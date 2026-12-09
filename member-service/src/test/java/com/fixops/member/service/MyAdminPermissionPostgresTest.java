package com.fixops.member.service;

import java.util.List;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class MyAdminPermissionPostgresTest {
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
    private static JdbcTemplate db;
    private static TransactionTemplate tx;
    private static MyAdminPermissionService service;
    private static int seq;
    private record Owner(long org,long actor,long membership){}
    @BeforeAll static void start(){
        postgres.start();
        var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        db=new JdbcTemplate(ds);
        tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        service=new MyAdminPermissionService(db);
    }
    @AfterAll static void stop(){postgres.stop();}
    private long member(boolean verified,boolean platform){
        return db.queryForObject("INSERT INTO members(email,password_hash,display_name,email_verified,platform_admin) VALUES (?,'fixture','Fixture',?,?) RETURNING id",Long.class,"fixture-"+(++seq)+"@example.test",verified,platform);
    }
    private Owner owner(String kind){
        return tx.execute(status->{
            long actor=member(true,false);
            long org=db.queryForObject("INSERT INTO organizations(applicant_id,name,kind,status) VALUES (?,'Fixture',?,'PENDING_APPROVAL') RETURNING id",Long.class,actor,kind);
            long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,org,actor);
            db.update("UPDATE organizations SET status='ACTIVE' WHERE id=?",org);
            return new Owner(org,actor,membership);
        });
    }
    private long complex(Owner o,String verification,String management,String access){
        long id=db.queryForObject("INSERT INTO apartment_complexes(display_name,road_address,verification_status) VALUES ('Fixture',?,?) RETURNING id",Long.class,"Fixture road "+(++seq),verification);
        db.update("INSERT INTO complex_managements(complex_id,organization_id,status,requested_by,started_at) VALUES (?,?,?,?,now())",id,o.org(),management,o.actor());
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'ADMIN',?)",o.membership(),id,access);
        return id;
    }
    private boolean has(MyAdminPermissionService.Snapshot s,Long complex,String code){
        return s.permissions().contains(new MyAdminPermissionService.Grant(complex==null?null:complex.toString(),code));
    }
    private void denied(long org,long actor){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.read(org,actor)).getStatusCode().value());
    }
    @Test void ownerBuildingUsesLiveVerifiedManagedComplexes(){
        Owner o=owner("BUILDING");
        long valid=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long revoked=complex(o,"VERIFIED","ACTIVE","REVOKED");
        long pending=complex(o,"VERIFIED","PENDING_APPROVAL","ACTIVE");
        long unverified=complex(o,"MANUAL_REVIEW","ACTIVE","ACTIVE");
        var s=service.read(o.org(),o.actor());
        assertEquals("OWNER",s.adminKind());
        assertEquals(Long.toString(o.membership()),s.membershipId());
        assertEquals("BUILDING",s.organizationKind());
        assertTrue(has(s,null,"STOCK_READ"));
        assertTrue(has(s,valid,"WORKORDER_READ"));
        assertFalse(has(s,null,"WORKORDER_READ"));
        assertFalse(has(s,valid,"STOCK_READ"));
        for(long id:List.of(revoked,pending,unverified))assertFalse(has(s,id,"WORKORDER_READ"));
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",o.membership(),valid);
        assertFalse(has(service.read(o.org(),o.actor()),valid,"WORKORDER_READ"));
    }
    @Test void factoryOwnerHasOnlyFactoryCatalogPermissions(){
        Owner o=owner("FACTORY");
        var s=service.read(o.org(),o.actor());
        assertEquals("FACTORY",s.organizationKind());
        assertTrue(has(s,null,"WORKORDER_READ"));
        assertTrue(has(s,null,"STOCK_WRITE"));
        assertFalse(has(s,null,"ROSTER_READ"));
        assertTrue(s.permissions().stream().allMatch(g->g.complexId()==null));
        assertEquals(db.queryForObject("SELECT count(*) FROM admin_permission_catalog WHERE factory_allowed",Integer.class).intValue(),s.permissions().size());
    }
    @Test void deniesForeignInactiveAndIneligibleActors(){
        Owner o=owner("BUILDING"),foreign=owner("FACTORY");
        denied(o.org(),foreign.actor());
        long tech=member(true,false),inactive=member(true,false);
        db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN')",o.org(),tech);
        db.update("INSERT INTO organization_members(organization_id,member_id,role,status) VALUES (?,?,'ADMIN','INACTIVE')",o.org(),inactive);
        denied(o.org(),tech);
        denied(o.org(),inactive);
        db.update("UPDATE members SET email_verified=false WHERE id=?",o.actor());
        denied(o.org(),o.actor());
        db.update("UPDATE members SET email_verified=true,platform_admin=true WHERE id=?",o.actor());
        denied(o.org(),o.actor());
    }
    @Test void productionActivationGatesRemainClosed(){
        Owner o=owner("FACTORY");
        long delegate=member(true,false);
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN')",o.org(),delegate));
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_member_permissions(organization_member_id,permission_code,granted_by) VALUES (?,'STOCK_READ',?)",o.membership(),o.actor()));
        denied(o.org(),delegate);
    }
    @Test void delegatedReadModelUsesOnlyGrantedScopesInRollbackFixture(){
        Owner o=owner("BUILDING");
        long valid=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long revoked=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long delegate=member(true,false);
        // DDL is transactional in PostgreSQL. Only this disposable test transaction
        // bypasses the two future-activation gates; rollback restores both triggers.
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            db.execute("ALTER TABLE organization_members DISABLE TRIGGER trg_initial_organization_admin_guard");
            db.execute("ALTER TABLE organization_member_permissions DISABLE TRIGGER trg_effective_admin_permission_gate");
            long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,o.org(),delegate);
            for(long id:List.of(valid,revoked))
                db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'ADMIN','ACTIVE')",membership,id);
            db.update("INSERT INTO organization_member_permissions(organization_member_id,permission_code,granted_by) VALUES (?,'STOCK_READ',?)",membership,o.actor());
            for(long id:List.of(valid,revoked))
                db.update("INSERT INTO organization_member_permissions(organization_member_id,complex_id,permission_code,granted_by) VALUES (?,?,'WORKORDER_READ',?)",membership,id,o.actor());
            var s=service.read(o.org(),delegate);
            assertEquals("DELEGATED",s.adminKind());
            assertEquals(Set.of(new MyAdminPermissionService.Grant(null,"STOCK_READ"),new MyAdminPermissionService.Grant(Long.toString(valid),"WORKORDER_READ"),new MyAdminPermissionService.Grant(Long.toString(revoked),"WORKORDER_READ")),Set.copyOf(s.permissions()));
            db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",membership,revoked);
            db.update("DELETE FROM organization_member_permissions WHERE organization_member_id=? AND permission_code='STOCK_READ'",membership);
            assertEquals(List.of(new MyAdminPermissionService.Grant(Long.toString(valid),"WORKORDER_READ")),service.read(o.org(),delegate).permissions());
            db.update("UPDATE organization_members SET status='INACTIVE' WHERE id=?",membership);
            denied(o.org(),delegate);
        });
        denied(o.org(),delegate);
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN')",o.org(),delegate));
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_member_permissions(organization_member_id,permission_code,granted_by) VALUES (?,'STOCK_READ',?)",o.membership(),o.actor()));
    }

    private void aiRead(long org,long actor,Long complex){
        String key="a".repeat(48);
        var controller=new com.fixops.member.web.InternalAuthorizationController(db,"","","",key);
        var token=new JwtAuthenticationToken(
            Jwt.withTokenValue("fixture").header("alg","RS256").subject(Long.toString(actor)).build());
        controller.checkInventoryOperation("ai",key,
            new com.fixops.member.web.InternalAuthorizationController.InventoryOperationScope(org,complex,"PART_READ"),token);
    }
    @Test void inventoryAiReadUsesActualPostgresGrants(){
        Owner o=owner("BUILDING");
        long valid=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long pending=complex(o,"VERIFIED","PENDING_APPROVAL","ACTIVE");
        assertDoesNotThrow(()->aiRead(o.org(),o.actor(),valid));
        assertThrows(ResponseStatusException.class,()->aiRead(o.org(),o.actor(),pending));
        long technician=member(true,false);
        long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN') RETURNING id",Long.class,o.org(),technician);
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'TECHNICIAN','ACTIVE')",membership,valid);
        assertDoesNotThrow(()->aiRead(o.org(),technician,valid));
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",membership,valid);
        assertThrows(ResponseStatusException.class,()->aiRead(o.org(),technician,valid));
        Owner factory=owner("FACTORY");
        assertDoesNotThrow(()->aiRead(factory.org(),factory.actor(),null));
        assertThrows(ResponseStatusException.class,()->aiRead(factory.org(),factory.actor(),valid));
        long delegate=member(true,false);
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            db.execute("ALTER TABLE organization_members DISABLE TRIGGER trg_initial_organization_admin_guard");
            db.execute("ALTER TABLE organization_member_permissions DISABLE TRIGGER trg_effective_admin_permission_gate");
            long delegated=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,o.org(),delegate);
            assertThrows(ResponseStatusException.class,()->aiRead(o.org(),delegate,valid));
            db.update("INSERT INTO organization_member_permissions(organization_member_id,permission_code,granted_by) VALUES (?,'PART_READ',?)",delegated,o.actor());
            assertDoesNotThrow(()->aiRead(o.org(),delegate,valid));
            db.update("DELETE FROM organization_member_permissions WHERE organization_member_id=? AND permission_code='PART_READ'",delegated);
            assertThrows(ResponseStatusException.class,()->aiRead(o.org(),delegate,valid));
        });
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN')",o.org(),delegate));
    }

    private void aiAssetRead(long org,long actor,Long complex,String operation){
        String key="a".repeat(48);
        var controller=new com.fixops.member.web.InternalAuthorizationController(db,"","","",key);
        var token=new JwtAuthenticationToken(
            Jwt.withTokenValue("fixture").header("alg","RS256").subject(Long.toString(actor)).build());
        controller.checkAssetOperation("ai",key,
            new com.fixops.member.web.InternalAuthorizationController.AssetOperationScope(org,complex,operation),token);
    }

    @Test void assetAiReadUsesActualPostgresGrants(){
        Owner o=owner("BUILDING");
        long valid=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long pending=complex(o,"VERIFIED","PENDING_APPROVAL","ACTIVE");
        assertDoesNotThrow(()->aiAssetRead(o.org(),o.actor(),valid,"ASSET_READ"));
        assertThrows(ResponseStatusException.class,()->aiAssetRead(o.org(),o.actor(),pending,"ASSET_READ"));
        for(String op:List.of("ASSET_WRITE","LOCATION_READ","LOCATION_WRITE","CATEGORY_WRITE"))
            assertThrows(ResponseStatusException.class,()->aiAssetRead(o.org(),o.actor(),valid,op));
        long technician=member(true,false);
        long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN') RETURNING id",Long.class,o.org(),technician);
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'TECHNICIAN','ACTIVE')",membership,valid);
        assertDoesNotThrow(()->aiAssetRead(o.org(),technician,valid,"ASSET_READ"));
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",membership,valid);
        assertThrows(ResponseStatusException.class,()->aiAssetRead(o.org(),technician,valid,"ASSET_READ"));
        long delegate=member(true,false);
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            db.execute("ALTER TABLE organization_members DISABLE TRIGGER trg_initial_organization_admin_guard");
            db.execute("ALTER TABLE organization_member_permissions DISABLE TRIGGER trg_effective_admin_permission_gate");
            long delegated=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,o.org(),delegate);
            db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'ADMIN','ACTIVE')",delegated,valid);
            assertThrows(ResponseStatusException.class,()->aiAssetRead(o.org(),delegate,valid,"ASSET_READ"));
            db.update("INSERT INTO organization_member_permissions(organization_member_id,complex_id,permission_code,granted_by) VALUES (?,?,'ASSET_READ',?)",delegated,valid,o.actor());
            assertDoesNotThrow(()->aiAssetRead(o.org(),delegate,valid,"ASSET_READ"));
            db.update("DELETE FROM organization_member_permissions WHERE organization_member_id=? AND permission_code='ASSET_READ'",delegated);
            assertThrows(ResponseStatusException.class,()->aiAssetRead(o.org(),delegate,valid,"ASSET_READ"));
        });
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN')",o.org(),delegate));
    }

    private void aiWorkOrderRead(long org,long actor,Long complex,String operation){
        String key="a".repeat(48);
        var controller=new com.fixops.member.web.InternalAuthorizationController(db,"","","",key);
        var token=new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject(Long.toString(actor)).build());
        controller.checkWorkOrderOperation("ai",key,
            new com.fixops.member.web.InternalAuthorizationController.WorkOrderOperationScope(org,complex,operation),token);
    }

    @Test void workOrderAiReadUsesActualPostgresGrants(){
        Owner o=owner("BUILDING");
        long valid=complex(o,"VERIFIED","ACTIVE","ACTIVE");
        long pending=complex(o,"VERIFIED","PENDING_APPROVAL","ACTIVE");
        assertDoesNotThrow(()->aiWorkOrderRead(o.org(),o.actor(),valid,"WORKORDER_ADMIN_READ"));
        assertDoesNotThrow(()->aiWorkOrderRead(o.org(),o.actor(),valid,"WORKORDER_READ"));
        assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),o.actor(),pending,"WORKORDER_READ"));
        Owner factory=owner("FACTORY");
        assertDoesNotThrow(()->aiWorkOrderRead(factory.org(),factory.actor(),null,"WORKORDER_ADMIN_READ"));
        assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(factory.org(),factory.actor(),valid,"WORKORDER_READ"));
        assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),factory.actor(),valid,"WORKORDER_READ"));
        long technician=member(true,false);
        long membership=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'TECHNICIAN') RETURNING id",Long.class,o.org(),technician);
        db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'TECHNICIAN','ACTIVE')",membership,valid);
        assertDoesNotThrow(()->aiWorkOrderRead(o.org(),technician,valid,"WORKORDER_READ"));
        assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),technician,valid,"WORKORDER_ADMIN_READ"));
        db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",membership,valid);
        assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),technician,valid,"WORKORDER_READ"));
        long delegate=member(true,false);
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            db.execute("ALTER TABLE organization_members DISABLE TRIGGER trg_initial_organization_admin_guard");
            db.execute("ALTER TABLE organization_member_permissions DISABLE TRIGGER trg_effective_admin_permission_gate");
            long delegated=db.queryForObject("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN') RETURNING id",Long.class,o.org(),delegate);
            db.update("INSERT INTO member_complex_access(organization_member_id,complex_id,access_scope,status) VALUES (?,?,'ADMIN','ACTIVE')",delegated,valid);
            assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),delegate,valid,"WORKORDER_READ"));
            db.update("INSERT INTO organization_member_permissions(organization_member_id,complex_id,permission_code,granted_by) VALUES (?,?,'WORKORDER_READ',?)",delegated,valid,o.actor());
            assertDoesNotThrow(()->aiWorkOrderRead(o.org(),delegate,valid,"WORKORDER_READ"));
            assertDoesNotThrow(()->aiWorkOrderRead(o.org(),delegate,valid,"WORKORDER_ADMIN_READ"));
            db.update("DELETE FROM organization_member_permissions WHERE organization_member_id=? AND permission_code='WORKORDER_READ'",delegated);
            assertThrows(ResponseStatusException.class,()->aiWorkOrderRead(o.org(),delegate,valid,"WORKORDER_ADMIN_READ"));
        });
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO organization_members(organization_id,member_id,role) VALUES (?,?,'ADMIN')",o.org(),delegate));
    }
}
