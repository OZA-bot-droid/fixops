package com.fixops.member.service;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DelegatedAdminActivationPostgresTest {
    private static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:16-alpine");
    private static JdbcTemplate db;
    private static TransactionTemplate tx;
    private static int seq;
    @BeforeAll static void start(){
        postgres.start();
        var ds=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        db=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    @AfterAll static void stop(){postgres.stop();}
    private long member(){return db.queryForObject("insert into members(email,password_hash,display_name,email_verified,platform_admin) values (?,'fixture','Fixture',true,false) returning id",Long.class,"delegate-"+(++seq)+"@example.test");}
    private record Fixture(long org,long owner,long target,long invitation){}
    private Fixture fixture(){return tx.execute(status->{
        long owner=member(),target=member();
        long org=db.queryForObject("insert into organizations(applicant_id,name,kind,status) values (?,'Fixture','FACTORY','PENDING_APPROVAL') returning id",Long.class,owner);
        db.update("insert into organization_members(organization_id,member_id,role) values (?,?,'ADMIN')",org,owner);
        db.update("update organizations set status='ACTIVE' where id=?",org);
        long invitation=db.queryForObject("insert into invitations(organization_id,email,token_hash,role,created_by,expires_at,accepted_at,accepted_by) select ?,email,?,'ADMIN',?,now()+interval '1 hour',now(),id from members where id=? returning id",Long.class,org,String.format("%064d",seq),owner,target);
        db.update("insert into admin_invitation_permissions(invitation_id,permission_code) values (?,'WORKORDER_READ')",invitation);
        return new Fixture(org,owner,target,invitation);
    });}
    private AdminLifecycleService enabled(AuthService auth){var service=new AdminLifecycleService(db,auth);ReflectionTestUtils.setField(service,"enabled",true);return service;}
    @Test void activateReplaceRevokeThroughRealTriggers(){
        var f=fixture();var auth=mock(AuthService.class);var svc=enabled(auth);
        assertThrows(ResponseStatusException.class,()->tx.execute(s->svc.activate(f.org,f.owner,f.invitation,"1")));
        assertThrows(ResponseStatusException.class,()->tx.execute(s->svc.activate(f.org,f.target,f.invitation,"0")));
        assertThrows(DataIntegrityViolationException.class,()->db.update("insert into organization_members(organization_id,member_id,role) values (?,?,'ADMIN')",f.org,f.target));
        tx.execute(s->svc.activate(f.org,f.owner,f.invitation,"0"));
        var read=new MyAdminPermissionService(db);var granted=read.read(f.org,f.target);
        assertEquals("DELEGATED",granted.adminKind());
        assertEquals(List.of(new MyAdminPermissionService.Grant(null,"WORKORDER_READ")),granted.permissions());
        assertEquals("ACTIVE",db.queryForObject("select status from organization_admin_invitation_states where id=?",String.class,f.invitation));
        assertThrows(ResponseStatusException.class,()->tx.execute(s->svc.activate(f.org,f.owner,f.invitation,"0")));
        var expected=tx.execute(s->svc.currentState(f.org,f.owner,f.target));
        tx.executeWithoutResult(s->svc.replace(f.org,f.owner,f.target,expected,List.of(),List.of(new AdminInvitationPermissionService.Selection(null,List.of("STOCK_READ"),List.of()))));
        assertEquals(List.of(new MyAdminPermissionService.Grant(null,"STOCK_READ")),read.read(f.org,f.target).permissions());
        assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->svc.revoke(f.org,f.owner,f.target,expected)));
        var actual=tx.execute(s->svc.currentState(f.org,f.owner,f.target));
        tx.executeWithoutResult(s->svc.revoke(f.org,f.owner,f.target,actual));
        assertThrows(ResponseStatusException.class,()->read.read(f.org,f.target));
        assertEquals("REVOKED",db.queryForObject("select status from organization_admin_invitation_states where id=?",String.class,f.invitation));
        assertEquals(f.owner,db.queryForObject("select owner_member_id from organization_admin_owners where organization_id=?",Long.class,f.org).longValue());
        verify(auth,times(3)).revokeMemberSessions(f.target);
    }
    @Test void disabledAndIncompleteActivationCannotCommit(){
        var f=fixture();var auth=mock(AuthService.class);var svc=new AdminLifecycleService(db,auth);
        assertThrows(ResponseStatusException.class,()->tx.execute(s->svc.activate(f.org,f.owner,f.invitation,"0")));
        assertThrows(RuntimeException.class,()->tx.executeWithoutResult(s->db.update("update invitations set activated_at=now() where id=?",f.invitation)));
        assertEquals(0L,db.queryForObject("select count(*) from invitations where id=? and activated_at is not null",Long.class,f.invitation).longValue());
        verifyNoInteractions(auth);
    }
}
