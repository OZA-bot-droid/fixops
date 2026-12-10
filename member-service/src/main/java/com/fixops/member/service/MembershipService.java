package com.fixops.member.service;

import com.fixops.member.model.Organization;
import com.fixops.member.repo.OrganizationRepository;
import com.fixops.member.repo.MemberRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class MembershipService {
    private final JdbcTemplate db;
    private final OrganizationRepository orgs;
    private final MemberRepository members;
    private final AuthService auth;
    private final SecureRandom random = new SecureRandom();

    public MembershipService(JdbcTemplate db, OrganizationRepository orgs, MemberRepository members, AuthService auth) {
        this.db=db; this.orgs=orgs; this.members=members; this.auth=auth;
    }

    private ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED"); }
    private ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION"); }
    private ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND"); }
    private Organization lockOrg(long org) {
        var o=orgs.findByIdForUpdate(org).orElseThrow(this::missing);
        if (!"ACTIVE".equals(o.status)) throw conflict();
        return o;
    }
    private boolean verified(long member) {
        return members.findById(member).map(m->m.emailVerified && !m.platformAdmin).orElse(false);
    }
    // Residential USER membership is owned by HouseholdAccountService, not staff invitations or role edits.
    private void requirePersonalRole(Organization org,String role) {
        if("BUILDING".equals(org.kind)&&"USER".equals(role))throw denied();
    }
    private void requireUnaffiliated(long member) {
        db.queryForList("select id from members where id=? for update",member);
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from organization_members where member_id=? and status='ACTIVE')",Boolean.class,member))
            || Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from organizations where applicant_id=? and status='PENDING_APPROVAL')",Boolean.class,member))) throw conflict();
    }
    private boolean active(long org,long member) {
        return Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from organization_members where organization_id=? and member_id=? and status='ACTIVE')",Boolean.class,org,member));
    }
    private void audit(long org,long actor,String op,String target,String before,String after) {
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state) values (?,?,'membership',?,?,?,?)",actor,op,target,org,before,after);
    }
    private String hash(String raw) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public List<Map<String,Object>> search(String q,int page,int size) {
        return db.queryForList("select id,name,kind from organizations where status='ACTIVE' and position(lower(?) in lower(name))>0 order by id limit ? offset ?",q,size,(long)page*size);
    }
    @Transactional
    public List<Map<String,Object>> listMembers(long org,long actor,int page,int size) {
        return listMembers(org, actor, page, size, "", "", "ACTIVE");
    }
    @Transactional
    public List<Map<String,Object>> listMembers(long org,long actor,int page,int size,String q,String role,String status) {
        lockOrg(org); AdminPermissionPolicy.require(db,org,actor,null,"MEMBER_READ");
        if (q.length()>200 || !Set.of("", "ADMIN", "TECHNICIAN", "USER").contains(role)
                || !Set.of("ACTIVE", "INACTIVE", "ALL").contains(status))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return db.queryForList("""
            select om.id as membership_id, om.member_id, m.display_name, m.email, om.role, om.status,m.account_type
            from organization_members om join members m on m.id=om.member_id
            where om.organization_id=? and (?='ALL' or om.status=?)
              and (?='' or om.role=?)
              and (?='' or position(lower(?) in lower(m.display_name))>0 or position(lower(?) in lower(m.email))>0)
              and (m.account_type='PERSONAL' or (m.account_type='HOUSEHOLD' and exists(
                select 1 from household_accounts h
                join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id and cm.status='ACTIVE'
                join apartment_complexes c on c.id=h.complex_id and c.verification_status='VERIFIED'
                join organization_members adm on adm.organization_id=h.organization_id
                join member_complex_access a on a.organization_member_id=adm.id and a.complex_id=h.complex_id
                where h.member_id=m.id and h.organization_id=om.organization_id
                  and adm.member_id=? and adm.role='ADMIN' and adm.status='ACTIVE'
                  and a.access_scope='ADMIN' and a.status='ACTIVE'
                  and (exists(select 1 from organization_admin_owners own where own.organization_id=h.organization_id and own.owner_member_id=adm.member_id)
                    or exists(select 1 from organization_member_permissions g where g.organization_member_id=adm.id and g.complex_id=h.complex_id and g.permission_code='HOUSEHOLD_READ')))))
            order by om.id limit ? offset ?
            """,org,status,status,role,role,q,q,q,actor,size,(long)page*size);
    }
    @Transactional
    public Map<String,Object> request(long org,long actor) {
        // New membership is invitation-only; retain the endpoint for API compatibility.
        throw denied();
    }
    @Transactional
    public List<Map<String,Object>> pending(long org,long actor,int page,int size) {
        lockOrg(org); AdminPermissionPolicy.requireOwner(db,org,actor);
        return db.queryForList("""
            select j.id,j.member_id,j.status,j.created_at,m.display_name,m.email
            from join_requests j join members m on m.id=j.member_id
            where j.organization_id=? and j.status='PENDING_APPROVAL'
            order by j.id limit ? offset ?
            """,org,size,(long)page*size);
    }
    @Transactional
    public List<Map<String,Object>> mine(long org,long actor,int page,int size) {
        return db.queryForList("select id,status,created_at,reviewed_at from join_requests where organization_id=? and member_id=? order by id desc limit ? offset ?",org,actor,size,(long)page*size);
    }
    @Transactional
    public Map<String,Object> decide(long org,long actor,long request,boolean approve) {
        lockOrg(org); AdminPermissionPolicy.requireOwner(db,org,actor);
        var rows=db.queryForList("select member_id,status from join_requests where id=? and organization_id=? for update",request,org);
        if(rows.isEmpty()) throw missing();
        var row=rows.getFirst();
        if (!"PENDING_APPROVAL".equals(row.get("status"))) throw conflict();
        long target=((Number)row.get("member_id")).longValue();
        if (approve) throw denied(); // Legacy requests may be rejected, not approved.
        String next=approve?"APPROVED":"REJECTED";
        db.update("update join_requests set status=?,reviewed_by=?,reviewed_at=now() where id=?",next,actor,request);
        audit(org,actor,"JOIN_DECISION",Long.toString(target),"PENDING_APPROVAL",next);
        if(approve) auth.revokeMemberSessions(target);
        return Map.of("id",request,"status",next);
    }
    private void grant(long org,long member,String role) {
        requireUnaffiliated(member);
        db.update("insert into organization_members(organization_id,member_id,role,status) values (?,?,?,'ACTIVE') on conflict (organization_id,member_id) do update set role=excluded.role,status='ACTIVE'",org,member,role);
    }
    @Transactional
    public Map<String,Object> invite(long org,long actor,String email,String role) {
        return invite(org,actor,email,role,List.of());
    }
    @Transactional
    public Map<String,Object> invite(long org,long actor,String email,String role,List<Long> complexIds) {
        var organization=lockOrg(org);
        if (role==null || !Set.of("USER","TECHNICIAN","ADMIN").contains(role)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        requirePersonalRole(organization,role);
        if("TECHNICIAN".equals(role)) AdminPermissionPolicy.require(db,org,actor,null,"TECHNICIAN_INVITE");
        else AdminPermissionPolicy.requireOwner(db,org,actor);
        if(email==null||email.isBlank()||email.length()>255)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        email=email.trim().toLowerCase(Locale.ROOT);
        if("ADMIN".equals(role)) {
            OrganizationAdminPolicy.requireOwner(db,org,actor);
            db.update("update invitations set revoked_at=now() where organization_id=? and lower(email)=? and role='ADMIN' and revoked_at is null and accepted_at is null and expires_at<=now()",org,email);
            if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from invitations where organization_id=? and lower(email)=? and role='ADMIN' and revoked_at is null)",Boolean.class,org,email)))throw conflict();
        }
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from members m where lower(m.email)=? and (m.platform_admin or exists(select 1 from organization_members om where om.member_id=m.id and om.status='ACTIVE') or exists(select 1 from organizations o where o.applicant_id=m.id and o.status='PENDING_APPROVAL')))",Boolean.class,email.trim().toLowerCase(Locale.ROOT))))throw conflict();
        List<Long> scope=List.of();
        if("ADMIN".equals(role)){
            scope=AdminInvitationScopePolicy.normalize(organization.kind,complexIds);
            AdminInvitationScopePolicy.validate(db,org,actor,scope);
        }else if(complexIds==null||!complexIds.isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        byte[] bytes=new byte[32]; random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Long id=db.queryForObject("insert into invitations(organization_id,email,token_hash,role,created_by,expires_at) values (?,?,?,?,?,now()+interval '24 hours') returning id",Long.class,org,email.trim().toLowerCase(Locale.ROOT),hash(token),role,actor);
        if("ADMIN".equals(role)){
            AdminInvitationScopePolicy.replace(db,id,scope);
            AdminInvitationPermissionService.seedReadDefaults(db,id,organization.kind,scope);
        }
        audit(org,actor,"ADMIN".equals(role)?"ADMIN_INVITATION_CREATE":"INVITATION_CREATE",id.toString(),null,role);
        return Map.of("id",id,"token",token,"expiresIn",86400,"role",role);
    }
    @Transactional
    public Map<String,Object> accept(long actor,String token) {
        var member=members.findById(actor).orElseThrow(this::denied);
        if (!member.emailVerified || member.platformAdmin || member.email==null) throw denied();
        String digest=hash(token);
        var candidates=db.queryForList("select organization_id from invitations where token_hash=?",digest);
        if(candidates.isEmpty()) throw missing();
        long org=((Number)candidates.getFirst().get("organization_id")).longValue();
        var organization=lockOrg(org);
        var rows=db.queryForList("select id,email,role,created_by from invitations where token_hash=? and organization_id=? and accepted_at is null and revoked_at is null and expires_at>now() for update",digest,org);
        if(rows.isEmpty()) throw missing();
        var row=rows.getFirst();
        if(!member.email.equalsIgnoreCase((String)row.get("email"))) throw denied();
        if(active(org,actor)) throw conflict();
        String role=(String)row.get("role");
        requirePersonalRole(organization,role);
        if("ADMIN".equals(role)) {
            // Lock and revalidate current email/eligibility, not a cached Member entity or JWT role.
            OrganizationAdminPolicy.requireOwner(db,org,((Number)row.get("created_by")).longValue());
            requireUnaffiliated(actor);
            if(!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from members where id=? and account_type='PERSONAL' and email_verified and not platform_admin and lower(email)=lower(?))",Boolean.class,actor,row.get("email"))))throw denied();
            if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from invitations where role='ADMIN' and accepted_by=? and accepted_at is not null and revoked_at is null)",Boolean.class,actor)))throw conflict();
            var scope=AdminInvitationScopePolicy.normalize(organization.kind,AdminInvitationScopePolicy.load(db,((Number)row.get("id")).longValue()));
            AdminInvitationScopePolicy.validate(db,org,((Number)row.get("created_by")).longValue(),scope);
            if(db.update("update invitations set accepted_at=now(),accepted_by=? where id=? and accepted_at is null and revoked_at is null and expires_at>now()",actor,row.get("id"))!=1)throw conflict();
            audit(org,actor,"ADMIN_INVITATION_ACCEPT",row.get("id").toString(),"INVITED","PENDING_ACTIVATION");
            // No organization_members write, complex grant, JWT/session elevation or role change.
            return Map.of("organizationId",org,"role","ADMIN","status","PENDING_ACTIVATION");
        }
        // The issuer must still hold the same authority at acceptance time.
        long issuer=((Number)row.get("created_by")).longValue();
        if("TECHNICIAN".equals(role)) AdminPermissionPolicy.require(db,org,issuer,null,"TECHNICIAN_INVITE");
        else if("USER".equals(role)) AdminPermissionPolicy.requireOwner(db,org,issuer);
        else throw denied();
        requireUnaffiliated(actor);
        if(!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from members where id=? and account_type='PERSONAL' and email_verified and not platform_admin and lower(email)=lower(?))",Boolean.class,actor,row.get("email"))))throw denied();
        grant(org,actor,role);
        db.update("update invitations set accepted_at=now(),accepted_by=? where id=?",actor,row.get("id"));
        audit(org,actor,"INVITATION_ACCEPT",row.get("id").toString(),null,role);
        auth.revokeMemberSessions(actor);
        return Map.of("organizationId",org,"role",role);
    }
    @Transactional
    public List<Map<String,Object>> adminInvitations(long org,long actor,int page,int size) {
        return adminInvitations(org,actor,page,size,"all");
    }
    @Transactional
    public List<Map<String,Object>> adminInvitations(long org,long actor,int page,int size,String view) {
        lockOrg(org); OrganizationAdminPolicy.requireOwner(db,org,actor);
        if(page<0||page>10000||size<1||size>100||!Set.of("all","current","history").contains(view))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return db.queryForList("""
            select v.id,v.email,v.created_at,v.expires_at,v.accepted_by,v.accepted_at,v.revoked_at,v.status,
                   i.scope_version::text as scope_version
            from organization_admin_invitation_states v join invitations i on i.id=v.id
            where v.organization_id=? and (?='all'
                or (?='current' and v.status in ('INVITED','PENDING_ACTIVATION','ACTIVE'))
                or (?='history' and v.status in ('REVOKED','EXPIRED')))
            order by v.id desc limit ? offset ?
            """,org,view,view,view,size,(long)page*size);
    }
    @Transactional
    public Map<String,Object> revokeAdminInvitation(long org,long actor,long invitation) {
        lockOrg(org); OrganizationAdminPolicy.requireOwner(db,org,actor);
        if(invitation<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        var rows=db.queryForList("select id,accepted_at from invitations where id=? and organization_id=? and role='ADMIN' and revoked_at is null and activated_at is null and (accepted_at is not null or expires_at>now()) for update",invitation,org);
        if(rows.size()!=1)throw conflict();
        String before=rows.getFirst().get("accepted_at")==null?"INVITED":"PENDING_ACTIVATION";
        if(db.update("update invitations set revoked_at=now() where id=? and organization_id=? and role='ADMIN' and revoked_at is null",invitation,org)!=1)throw conflict();
        audit(org,actor,"ADMIN_INVITATION_REVOKE",Long.toString(invitation),before,"REVOKED");
        return Map.of("id",Long.toString(invitation),"status","REVOKED");
    }
    @Transactional
    public Map<String,Object> adminInvitationScope(long org,long actor,long invitation){
        lockOrg(org); OrganizationAdminPolicy.requireOwner(db,org,actor);
        var rows=db.queryForList("select scope_version from invitations where id=? and organization_id=? and role='ADMIN'",invitation,org);
        if(rows.size()!=1)throw missing();
        return Map.of("id",Long.toString(invitation),"scopeVersion",rows.getFirst().get("scope_version").toString(),
            "complexIds",AdminInvitationScopePolicy.load(db,invitation).stream().map(String::valueOf).toList());
    }
    @Transactional
    public Map<String,Object> replaceAdminInvitationScope(long org,long actor,long invitation,String expectedVersion,List<Long> complexIds){
        var organization=lockOrg(org); OrganizationAdminPolicy.requireOwner(db,org,actor);
        long expected=HouseholdOccupancyProfileService.decimal(expectedVersion,true);
        var rows=db.queryForList("select scope_version,created_by from invitations where id=? and organization_id=? and role='ADMIN' and revoked_at is null and activated_at is null and (accepted_at is not null or expires_at>now()) for update",invitation,org);
        if(rows.size()!=1)throw conflict();
        var row=rows.getFirst();
        long current=((Number)row.get("scope_version")).longValue();
        if(current!=expected||current==Long.MAX_VALUE||((Number)row.get("created_by")).longValue()!=actor)throw conflict();
        var scope=AdminInvitationScopePolicy.normalize(organization.kind,complexIds);
        AdminInvitationScopePolicy.validate(db,org,actor,scope);
        AdminInvitationScopePolicy.replace(db,invitation,scope);
        if(db.update("update invitations set scope_version=scope_version+1 where id=? and scope_version=?",invitation,current)!=1)throw conflict();
        audit(org,actor,"ADMIN_INVITATION_SCOPE_CHANGE",Long.toString(invitation),Long.toString(current),Long.toString(current+1));
        return Map.of("id",Long.toString(invitation),"scopeVersion",Long.toString(current+1),"complexIds",scope.stream().map(String::valueOf).toList());
    }
    @Transactional
    public Map<String,Object> changeRole(long org,long actor,long target,String role) {
        var organization=lockOrg(org); AdminPermissionPolicy.requireOwner(db,org,actor);
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from household_accounts where member_id=? and organization_id=?)",Boolean.class,target,org)))throw denied();
        if (!Set.of("ADMIN","TECHNICIAN","USER").contains(role)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        requirePersonalRole(organization,role);
        var rows=db.queryForList("select role from organization_members where organization_id=? and member_id=? and status='ACTIVE' for update",org,target);
        if(rows.isEmpty()) throw missing();
        String before=(String)rows.getFirst().get("role");
        if(before.equals(role)) return Map.of("memberId",target,"role",role);
        // Do not activate delegated ADMIN until every service enforces granular authorization.
        if("ADMIN".equals(role)||"ADMIN".equals(before)) throw conflict();
        protectLastAdmin(org,before,target);
        // Never inherit a different role's scope. Reassignment requires explicit approval.
        revokeScopes(org,target);
        db.update("update organization_members set role=? where organization_id=? and member_id=?",role,org,target);
        audit(org,actor,"MEMBER_ROLE_CHANGE",Long.toString(target),before,role);
        auth.revokeMemberSessions(target);
        return Map.of("memberId",target,"role",role);
    }
    @Transactional
    public Map<String,Object> deactivate(long org,long actor,long target) {
        lockOrg(org);
        // Authorize before reading the target. Organization-wide staff management is explicit.
        if(actor!=target) AdminPermissionPolicy.require(db,org,actor,null,"TECHNICIAN_MANAGE");
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from household_accounts where member_id=? and organization_id=?)",Boolean.class,target,org)))throw denied();
        var rows=db.queryForList("select om.role,om.status from organization_members om join members m on m.id=om.member_id and m.account_type='PERSONAL' and not m.platform_admin where om.organization_id=? and om.member_id=? for update of om",org,target);
        if(rows.isEmpty())throw missing();
        var row=rows.getFirst();
        String targetRole=(String)row.get("role");
        if("ADMIN".equals(targetRole)) {
            // Admin removal/leave is handled only by the later dedicated lifecycle.
            throw denied();
        }
        if(actor!=target&&!"TECHNICIAN".equals(targetRole)) AdminPermissionPolicy.requireOwner(db,org,actor);
        if("INACTIVE".equals(row.get("status")))return Map.of("memberId",target,"status","INACTIVE");
        protectLastAdmin(org,(String)row.get("role"),target);
        revokeScopes(org,target);
        db.update("update organization_members set status='INACTIVE' where organization_id=? and member_id=?",org,target);
        db.update("update join_requests set status='REJECTED',reviewed_by=?,reviewed_at=now() where organization_id=? and member_id=? and status='PENDING_APPROVAL'",actor,org,target);
        db.update("update invitations set expires_at=now() where organization_id=? and email=(select email from members where id=?) and accepted_at is null and expires_at>now()",org,target);
        audit(org,actor,"MEMBER_DEACTIVATE",Long.toString(target),"ACTIVE","INACTIVE");
        auth.revokeMemberSessions(target);
        return Map.of("memberId",target,"status","INACTIVE");
    }
    private void revokeScopes(long org,long target){
        db.update("update member_complex_access a set status='REVOKED' from organization_members om where a.organization_member_id=om.id and om.organization_id=? and om.member_id=? and a.status='ACTIVE'",org,target);
    }
    private void protectLastAdmin(long org,String before,long target) {
        if ("ADMIN".equals(before) && OrganizationAdminPolicy.isOwner(db,org,target)) throw conflict();
        if ("ADMIN".equals(before) && db.queryForObject("select count(*) from organization_members where organization_id=? and status='ACTIVE' and role='ADMIN'",Long.class,org)<=1) throw conflict();
        if ("ADMIN".equals(before) && Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from member_complex_access a
              join organization_members om on om.id=a.organization_member_id
              join complex_managements m on m.complex_id=a.complex_id and m.organization_id=om.organization_id and m.status='ACTIVE'
              where om.organization_id=? and om.member_id=? and a.status='ACTIVE' and a.access_scope='ADMIN'
              and not exists(select 1 from member_complex_access b join organization_members other on other.id=b.organization_member_id
                where b.complex_id=a.complex_id and b.status='ACTIVE' and b.access_scope='ADMIN'
                and other.organization_id=om.organization_id and other.member_id<>om.member_id and other.role='ADMIN' and other.status='ACTIVE'))
            """,Boolean.class,org,target)))throw conflict();
    }
}
