package com.fixops.member.service;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Roster maintenance only; no enrollment, approval or account issuance. */
@Service
public class RosterEntryManagementService {
    private final JdbcTemplate db;
    public RosterEntryManagementService(JdbcTemplate db) {
        this.db = db;
    }
    private static ResponseStatusException fail(HttpStatus status, String code) {
        return new ResponseStatusException(status, code);
    }
    private static ResponseStatusException conflict() {
        return fail(HttpStatus.CONFLICT, "INVALID_STATE_TRANSITION");
    }
    private void scope(long actor, long org, long complex,String permission) {
        db.queryForList("select id from organizations where id=? for update", org);
        db.queryForList("select id from apartment_complexes where id=? for update", complex);
        AdminPermissionPolicy.require(db,org,actor,complex,permission);
    }
    @Transactional
    public List<Map<String,Object>> list(long actor, long org, long complex, int page, int size, String q) {
        if (actor<=0 || org<=0 || complex<=0 || page<0 || page>10000 || size<1 || size>50 || q==null || q.length()>100)
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        scope(actor,org,complex,"ROSTER_READ");
        return db.queryForList("""
            select e.id,e.name,e.building_no,e.unit_no
            from roster_entries e join resident_rosters r on r.id=e.roster_id
            where r.organization_id=? and r.complex_id=? and r.status='ACTIVE' and e.status='ACTIVE'
            and (strpos(lower(e.name),lower(?))>0 or strpos(e.building_no,?)>0 or strpos(e.unit_no,?)>0)
            order by e.id limit ? offset ?
            """, org,complex,q,q,q,size,(long)page*size);
    }
    @Transactional
    public Map<String,Object> moveOut(long actor, long org, long complex, long entry, boolean confirmed) {
        if (!confirmed || actor<=0 || org<=0 || complex<=0 || entry<=0)
            throw fail(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        scope(actor,org,complex,"ROSTER_WRITE");
        var rows=db.queryForList("""
            select e.id,e.roster_id,e.status
            from roster_entries e join resident_rosters r on r.id=e.roster_id
            where e.id=? and r.organization_id=? and r.complex_id=? and r.status='ACTIVE' for update of e,r
            """,entry,org,complex);
        if(rows.size()!=1)throw fail(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        var e=rows.getFirst();
        if(!"ACTIVE".equals(e.get("status")))throw conflict();

        if(db.update("update roster_entries set status='MOVED_OUT',move_out=current_date where id=? and status='ACTIVE' and (move_in is null or move_in<=current_date)",entry)!=1)throw conflict();
        db.update("update resident_rosters set version=version+1 where id=?",e.get("roster_id"));
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state) values (?,?,'roster_entry',?,?,?,?)",actor,"RESIDENT_MANUAL_MOVE_OUT",Long.toString(entry),org,"ACTIVE","MOVED_OUT");
        // Household accounts and their occupancy/session state are intentionally untouched.
        return Map.of("id",entry,"status","MOVED_OUT");
    }
}
