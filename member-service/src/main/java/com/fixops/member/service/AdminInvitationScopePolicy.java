package com.fixops.member.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Prepared scope only; caller must hold the organization lock. */
final class AdminInvitationScopePolicy {
    private AdminInvitationScopePolicy() {}
    static List<Long> normalize(String kind,List<Long> requested){
        if(requested==null||requested.size()>100)throw invalid();
        var unique=new TreeSet<Long>();
        for(Long id:requested)if(id==null||id<=0||!unique.add(id))throw invalid();
        if(("BUILDING".equals(kind)&&unique.isEmpty())||("FACTORY".equals(kind)&&!unique.isEmpty())
            ||!("BUILDING".equals(kind)||"FACTORY".equals(kind)))throw invalid();
        return List.copyOf(unique);
    }
    static void validate(JdbcTemplate db,long org,long owner,List<Long> ids){
        for(long id:ids){
            // Preserve organization -> complex lock order, with ascending IDs.
            if(db.queryForList("select id from apartment_complexes where id=? for update",id).size()!=1)throw denied();
            if(!Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from complex_managements cm
                  join apartment_complexes c on c.id=cm.complex_id and c.verification_status='VERIFIED'
                  join organization_admin_owners own on own.organization_id=cm.organization_id and own.owner_member_id=?
                  join organization_members om on om.organization_id=cm.organization_id and om.member_id=own.owner_member_id
                    and om.role='ADMIN' and om.status='ACTIVE'
                  join member_complex_access a on a.organization_member_id=om.id and a.complex_id=cm.complex_id
                    and a.access_scope='ADMIN' and a.status='ACTIVE'
                  where cm.organization_id=? and cm.complex_id=? and cm.status='ACTIVE')
                """,Boolean.class,owner,org,id)))throw denied();
        }
    }
    static List<Long> load(JdbcTemplate db,long invitation){
        return db.queryForList("select complex_id from admin_invitation_complex_scopes where invitation_id=? order by complex_id",Long.class,invitation);
    }
    static void replace(JdbcTemplate db,long invitation,List<Long> ids){
        var existing=load(db,invitation);
        for(long id:existing)if(!ids.contains(id))db.update("delete from admin_invitation_complex_scopes where invitation_id=? and complex_id=?",invitation,id);
        for(long id:ids)if(!existing.contains(id)&&db.update("insert into admin_invitation_complex_scopes(invitation_id,complex_id) values (?,?)",invitation,id)!=1)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
}
