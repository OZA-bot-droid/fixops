package com.fixops.member.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Internal lifecycle transaction implementation. No HTTP endpoint or activation switch
 * is exposed here. V28 and V31 still reject effective grant/owner mutations.
 * Activation requires a separately reviewed migration and explicit lifecycle admission.
 */
@Service
public class AdminLifecycleService {
    private final JdbcTemplate db;
    private final AuthService auth;
    public AdminLifecycleService(JdbcTemplate db, AuthService auth){this.db=db;this.auth=auth;}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private String lockOwner(long org,long actor,long target){
        if(org<=0||actor<=0||target<=0||actor==target)throw invalid();
        var rows=db.queryForList("select kind from organizations where id=? and status='ACTIVE' for update",org);
        if(rows.size()!=1)throw denied();
        OrganizationAdminPolicy.requireOwner(db,org,actor);
        return (String)rows.getFirst().get("kind");
    }
    @Transactional
    public Map<String,Object> status(long org,long actor){
        if(org<=0||actor<=0)throw invalid();
        if(db.queryForList("select id from organizations where id=? and status=\'ACTIVE\' for update",org).size()!=1)throw denied();
        OrganizationAdminPolicy.requireOwner(db,org,actor);
        return Map.of("enabled",false,"reason","PENDING_ACTIVATION_GATE");
    }
    private long lockDelegate(long org,long target){
        var rows=db.queryForList("""
            select om.id from organization_members om join members m on m.id=om.member_id
            where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
              and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
              and not exists(select 1 from organization_admin_owners own where own.organization_id=om.organization_id and own.owner_member_id=om.member_id)
            for update of om,m
            """,org,target);
        if(rows.size()!=1)throw conflict();
        return ((Number)rows.getFirst().get("id")).longValue();
    }
    private void requireOne(int count){if(count!=1)throw conflict();}
    private void audit(long org,long actor,long target,String op,String before,String after){
        requireOne(db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state) values (?,?,'membership',?,?,?,?)",actor,op,Long.toString(target),org,before,after));
    }
    // Compare the caller's last observed state to the locked current state. Never use an
    // invitation proposal as an effective grant, and never promote via general role edit.
    public record Grant(String complexId,String code){}
    public record State(List<Long> complexIds,List<Grant> grants){}
    private static String summary(State state){return "DELEGATED scopes="+state.complexIds().size()+" grants="+state.grants().size();}
    private State state(long membership){
        var ids=db.queryForList("select complex_id from member_complex_access where organization_member_id=? and access_scope='ADMIN' and status='ACTIVE' order by complex_id",Long.class,membership);
        var grants=db.query("select complex_id::text,permission_code from organization_member_permissions where organization_member_id=? order by complex_id nulls first,permission_code",(r,n)->new Grant(r.getString(1),r.getString(2)),membership);
        return new State(List.copyOf(ids),List.copyOf(grants));
    }
    static void requireExpected(State expected,State actual){
        if(expected==null||expected.complexIds()==null||expected.grants()==null||!expected.equals(actual))throw conflict();
    }
    private List<AdminInvitationPermissionService.Grant> validate(String kind,List<Long> scopes,List<AdminInvitationPermissionService.Selection> selections){
        var definitions=new HashMap<String,AdminInvitationPermissionService.Definition>();
        for(var p:db.queryForList("select code,building_scope,factory_allowed from admin_permission_catalog"))
            definitions.put((String)p.get("code"),new AdminInvitationPermissionService.Definition((String)p.get("building_scope"),Boolean.TRUE.equals(p.get("factory_allowed"))));
        var bundles=new HashMap<String,Set<String>>();
        for(var b:db.queryForList("select bundle_code,permission_code from admin_permission_bundle_items"))
            bundles.computeIfAbsent((String)b.get("bundle_code"),k->new HashSet<>()).add((String)b.get("permission_code"));
        var grants=AdminInvitationPermissionService.expand(kind,scopes,definitions,bundles,selections);
        if(grants.isEmpty())throw invalid();
        return grants;
    }
    @Transactional
    public void replace(long org,long actor,long target,State expected,List<Long> complexIds,List<AdminInvitationPermissionService.Selection> selections){
        String kind=lockOwner(org,actor,target);
        long membership=lockDelegate(org,target);
        requireExpected(expected,state(membership));
        var scopes=AdminInvitationScopePolicy.normalize(kind,complexIds);
        AdminInvitationScopePolicy.validate(db,org,actor,scopes);
        var grants=validate(kind,scopes,selections);
        db.update("delete from organization_member_permissions where organization_member_id=?",membership);
        db.update("update member_complex_access set status='REVOKED' where organization_member_id=? and status='ACTIVE'",membership);
        for(long id:scopes)requireOne(db.update("insert into member_complex_access(organization_member_id,complex_id,access_scope,status) values (?,?,'ADMIN','ACTIVE') on conflict(organization_member_id,complex_id) do update set access_scope='ADMIN',status='ACTIVE'",membership,id));
        for(var g:grants)requireOne(db.update("insert into organization_member_permissions(organization_member_id,complex_id,permission_code,granted_by) values (?,?,?,?)",membership,g.complexId(),g.code(),actor));
        audit(org,actor,target,"ADMIN_PERMISSION_REPLACE",summary(expected),summary(state(membership)));
        auth.revokeMemberSessions(target);
    }
    @Transactional
    public void revoke(long org,long actor,long target,State expected){
        lockOwner(org,actor,target);
        long membership=lockDelegate(org,target);
        requireExpected(expected,state(membership));
        // Owner must retain coverage of all currently assigned complexes.
        AdminInvitationScopePolicy.validate(db,org,actor,state(membership).complexIds());
        db.update("delete from organization_member_permissions where organization_member_id=?",membership);
        db.update("update member_complex_access set status='REVOKED' where organization_member_id=? and status='ACTIVE'",membership);
        requireOne(db.update("update organization_members set status='INACTIVE' where id=? and organization_id=? and role='ADMIN' and status='ACTIVE'",membership,org));
        audit(org,actor,target,"ADMIN_DELEGATION_REVOKE",summary(expected),"INACTIVE");
        auth.revokeMemberSessions(target);
    }
    @Transactional
    public void transfer(long org,long actor,long target,State expected){
        String kind=lockOwner(org,actor,target);
        long membership=lockDelegate(org,target);
        requireExpected(expected,state(membership));
        // Require complete scope before owner transfer; former owner is deactivated,
        // not implicitly granted broad delegated permissions.
        if("BUILDING".equals(kind)){
            var all=db.queryForList("select complex_id from complex_managements where organization_id=? and status='ACTIVE' order by complex_id",Long.class,org);
            AdminInvitationScopePolicy.validate(db,org,actor,all);
            if(!state(membership).complexIds().equals(all))throw conflict();
        }
        requireOne(db.update("update organization_admin_owners set owner_member_id=?,assigned_at=now() where organization_id=? and owner_member_id=?",target,org,actor));
        db.update("delete from organization_member_permissions where organization_member_id=?",membership);
        db.update("delete from organization_member_permissions where organization_member_id in (select id from organization_members where organization_id=? and member_id=?)",org,actor);
        db.update("update member_complex_access set status='REVOKED' where organization_member_id in (select id from organization_members where organization_id=? and member_id=?)",org,actor);
        requireOne(db.update("update organization_members set status='INACTIVE' where organization_id=? and member_id=? and role='ADMIN' and status='ACTIVE'",org,actor));
        db.update("update invitations set revoked_at=now() where organization_id=? and role='ADMIN' and created_by=? and revoked_at is null",org,actor);
        audit(org,actor,target,"ADMIN_OWNER_TRANSFER","DELEGATED","OWNER");
        auth.revokeMemberSessions(actor);
        auth.revokeMemberSessions(target);
    }
}
