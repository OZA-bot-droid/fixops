package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class DirectResidentReviewService {
    private final JdbcTemplate db;
    private final AssetUnitClient asset;
    private final RosterCrypto crypto;
    private final AuthService auth;
    public DirectResidentReviewService(JdbcTemplate db, AssetUnitClient asset, RosterCrypto crypto, AuthService auth) {
        this.db=db; this.asset=asset; this.crypto=crypto; this.auth=auth;
    }
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private boolean exists(String sql,Object... args){return Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,args));}
    private static long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private void scope(long actor,long org,long complex){
        db.queryForList("select id from organizations where id=? for update",org);
        db.queryForList("select id from apartment_complexes where id=? for update",complex);
        if(!exists("""
            select exists(select 1 from complex_managements m join organizations o on o.id=m.organization_id
            join apartment_complexes c on c.id=m.complex_id where m.organization_id=? and m.complex_id=?
            and m.status='ACTIVE' and o.status='ACTIVE' and o.kind='BUILDING' and c.verification_status='VERIFIED')
            """,org,complex))throw missing();
        if(!exists("""
            select exists(select 1 from organization_members m join member_complex_access a on a.organization_member_id=m.id
            where m.member_id=? and m.organization_id=? and m.role='ADMIN' and m.status='ACTIVE'
            and a.complex_id=? and a.access_scope='ADMIN' and a.status='ACTIVE')
            """,actor,org,complex))throw denied();
    }
    @Transactional
    public List<Map<String,Object>> pending(long actor,long org,long complex,int page,int size){
        scope(actor,org,complex);
        return db.queryForList("""
            select a.id,a.member_id,m.display_name,a.building_no,a.unit_no,a.location_id,a.status,a.created_at
            from direct_resident_applications a join members m on m.id=a.member_id
            where a.organization_id=? and a.complex_id=? and a.status='PENDING_REVIEW'
            order by a.id limit ? offset ?
            """,org,complex,size,(long)page*size);
    }
    @Transactional
    public Map<String,Object> decide(long actor,long org,long complex,long id,boolean approve,boolean confirmed,String name,String contact){
        scope(actor,org,complex);
        var rows=db.queryForList("select * from direct_resident_applications where id=? and organization_id=? and complex_id=? for update",id,org,complex);
        if(rows.size()!=1)throw missing();
        var row=rows.getFirst();
        if(!"PENDING_REVIEW".equals(row.get("status")))throw conflict();
        long member=num(row,"member_id");
        if(actor==member)throw denied();
        if(approve){
            if(!confirmed||name==null||name.isBlank()||name.strip().length()>100||contact==null)throw invalid();
            String normalized;
            try{normalized=crypto.normalize(contact);}catch(IllegalArgumentException ex){throw invalid();}
            db.queryForList("select id from members where id=? for update",member);
            if(!exists("select exists(select 1 from members where id=? and email_verified=true)",member))throw conflict();
            var memberships=db.queryForList("select id,role,status from organization_members where organization_id=? and member_id=? for update",org,member);
            if(!memberships.isEmpty()&&(!"USER".equals(memberships.getFirst().get("role"))||!"ACTIVE".equals(memberships.getFirst().get("status"))))throw conflict();
            if(exists("select exists(select 1 from member_complex_access a join organization_members m on m.id=a.organization_member_id where m.member_id=? and m.organization_id=? and a.complex_id=? and a.status='ACTIVE')",member,org,complex))throw conflict();
            if(exists("select exists(select 1 from resident_units u join organization_members m on m.id=u.organization_member_id where m.member_id=? and m.organization_id=? and u.complex_id=? and u.status='ACTIVE')",member,org,complex))throw conflict();
            if(exists("select exists(select 1 from resident_enrollments e where e.member_id=? and e.complex_id=? and (e.status='PENDING_REVIEW' or (e.status='PENDING_VERIFICATION' and exists(select 1 from verification_challenges v where v.id=e.challenge_id and v.expires_at>now() and v.consumed_at is null and v.attempts<5))))",member,complex))throw conflict();
            String building=(String)row.get("building_no"),unit=(String)row.get("unit_no");
            long location=num(row,"location_id");
            if(asset.resolve(org,complex,building,unit).filter(x->x==location).isEmpty())throw conflict();
            // Reuse only an exact, unclaimed active entry; never overwrite identity or revive moved-out rows.
            crypto.requireConfigured();
            db.update("insert into resident_rosters(complex_id,organization_id) values (?,?) on conflict(complex_id,organization_id) do nothing",complex,org);
            var rosters=db.queryForList("select id from resident_rosters where complex_id=? and organization_id=? and status='ACTIVE' for update",complex,org);
            if(rosters.size()!=1)throw conflict();
            long roster=num(rosters.getFirst(),"id");
            String lookup=crypto.lookup(roster,normalized);
            var entries=db.queryForList("""
                insert into roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status,location_id)
                values (?,?,?,?,?,?,'ACTIVE',?) on conflict(roster_id,building_no,unit_no,contact_lookup_hmac) do nothing returning id
                """,roster,building,unit,name.strip(),crypto.encrypt(roster,normalized),lookup,location);
            long entry;
            if(entries.size()==1){
                entry=num(entries.getFirst(),"id");
            }else{
                var matches=db.queryForList("""
                    select id,name,status,location_id from roster_entries
                    where roster_id=? and building_no=? and unit_no=? and contact_lookup_hmac=? for update
                    """,roster,building,unit,lookup);
                if(matches.size()!=1)throw conflict();
                var existing=matches.getFirst();
                if(!"ACTIVE".equals(existing.get("status"))||!name.strip().equals(existing.get("name"))
                    ||(existing.get("location_id")!=null&&num(existing,"location_id")!=location))throw conflict();
                entry=num(existing,"id");
                // Historical links and live credentials require explicit administrator resolution.
                if(exists("select exists(select 1 from resident_units where roster_entry_id=?)",entry))throw conflict();
                if(exists("select exists(select 1 from resident_registration_codes where roster_entry_id=? and consumed_at is null and revoked_at is null and expires_at>now())",entry))throw conflict();
                if(exists("""
                    select exists(select 1 from resident_enrollments e where e.roster_id=? and e.building_no=? and e.unit_no=? and e.contact_lookup_hmac=?
                    and (e.status='PENDING_REVIEW' or (e.status='PENDING_VERIFICATION' and exists(select 1 from verification_challenges v where v.id=e.challenge_id and v.expires_at>now() and v.consumed_at is null and v.attempts<5))))
                    """,roster,building,unit,lookup))throw conflict();
                db.update("update roster_entries set location_id=? where id=?",location,entry);
                db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,after_state) values (?,'DIRECT_RESIDENT_REUSE','roster_entry',?,?,'ACTIVE')",actor,Long.toString(entry),org);
            }
            db.update("update resident_rosters set version=version+1 where id=?",roster);
            if(memberships.isEmpty())db.update("insert into organization_members(organization_id,member_id,role,status) values (?,?,'USER','ACTIVE')",org,member);
            long membership=db.queryForObject("select id from organization_members where organization_id=? and member_id=?",Long.class,org,member);
            db.update("insert into resident_units(organization_member_id,roster_entry_id,complex_id,location_id,status) values (?,?,?,?,'ACTIVE')",membership,entry,complex,location);
            // Never replace a live grant. Existing inactive non-resident grants are also rejected.
            if(db.update("""
                insert into member_complex_access(organization_member_id,complex_id,access_scope,status) values (?,?,'RESIDENT','ACTIVE')
                on conflict(organization_member_id,complex_id) do update set status='ACTIVE'
                where member_complex_access.status='REVOKED' and member_complex_access.access_scope='RESIDENT'
                """,membership,complex)!=1)throw conflict();
        }
        String status=approve?"APPROVED":"REJECTED";
        if(db.update("update direct_resident_applications set status=?,reviewed_by=?,reviewed_at=now() where id=? and status='PENDING_REVIEW'",status,actor,id)!=1)throw conflict();
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state) values (?,?,'direct_resident_application',?,?,'PENDING_REVIEW',?)",actor,approve?"DIRECT_RESIDENT_APPROVE":"DIRECT_RESIDENT_REJECT",Long.toString(id),org,status);
        if(approve)auth.revokeMemberSessions(member);
        return Map.of("id",id,"status",status);
    }
}
