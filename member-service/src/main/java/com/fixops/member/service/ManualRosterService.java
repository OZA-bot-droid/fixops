package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

/** Independent roster entry creation; never grants membership or authentication. */
@Service
public class ManualRosterService {
    private final JdbcTemplate db;
    private final RosterCrypto crypto;
    private final AssetUnitClient asset;

    public ManualRosterService(JdbcTemplate db, RosterCrypto crypto, AssetUnitClient asset) {
        this.db = db;
        this.crypto = crypto;
        this.asset = asset;
    }

    private static ResponseStatusException fail(HttpStatus status, String code) {
        return new ResponseStatusException(status, code);
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(db.queryForObject(sql, Boolean.class, args));
    }

    private static long number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    // Preserve organization -> complex -> roster lock order used by imports.
    private long lockScope(long actor, long complex) {
        var owners = db.queryForList("select organization_id from complex_managements where complex_id=? and status='ACTIVE'", complex);
        if (owners.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        if (owners.size() != 1) throw fail(HttpStatus.CONFLICT, "INVALID_STATE_TRANSITION");
        long org = number(owners.getFirst(), "organization_id");
        db.queryForList("select id from organizations where id=? for update", org);
        db.queryForList("select id from apartment_complexes where id=? for update", complex);
        if (!exists("""
            select exists(select 1 from complex_managements m
            join organizations o on o.id=m.organization_id
            join apartment_complexes c on c.id=m.complex_id
            where m.organization_id=? and m.complex_id=? and m.status='ACTIVE'
            and o.kind='BUILDING' and o.status='ACTIVE' and c.verification_status='VERIFIED')
            """, org, complex)) throw fail(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        AdminPermissionPolicy.require(db,org,actor,complex,"ROSTER_WRITE");
        return org;
    }

    @Transactional
    public Map<String, Object> registerManual(long actor, long complex, String building, String unit, String name, String contact) {
        if (actor <= 0 || complex <= 0 || building == null || unit == null || name == null)
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        building = building.strip(); unit = unit.strip(); name = name.strip();
        if (building.isBlank() || unit.isBlank() || name.isBlank() || building.length() > 40 || unit.length() > 40 || name.length() > 100)
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        long org = lockScope(actor, complex);
        String normalized;
        try { normalized = crypto.normalize(contact); }
        catch (IllegalArgumentException ex) { throw fail(HttpStatus.BAD_REQUEST, "INVALID_INPUT"); }
        crypto.requireConfigured();
        long location = asset.resolve(org, complex, building, unit)
            .orElseThrow(() -> fail(HttpStatus.UNPROCESSABLE_ENTITY, "ROSTER_VALIDATION_FAILED"));
        db.update("insert into resident_rosters(complex_id,organization_id) values (?,?) on conflict(complex_id,organization_id) do nothing", complex, org);
        var rosters = db.queryForList("select id from resident_rosters where complex_id=? and organization_id=? and status='ACTIVE' for update", complex, org);
        if (rosters.size() != 1) throw fail(HttpStatus.CONFLICT, "INVALID_STATE_TRANSITION");
        long roster = number(rosters.getFirst(), "id");
        String lookup = crypto.lookup(roster, normalized);
        var entries = db.queryForList("""
            insert into roster_entries(roster_id,building_no,unit_no,name,contact_ciphertext,contact_lookup_hmac,status,location_id)
            values (?,?,?,?,?,?,'ACTIVE',?)
            on conflict(roster_id,building_no,unit_no,contact_lookup_hmac) do nothing returning id
            """, roster, building, unit, name, crypto.encrypt(roster, normalized), lookup, location);
        if (entries.isEmpty()) throw fail(HttpStatus.CONFLICT, "ROSTER_IMPORT_CONFLICT");
        long entry = number(entries.getFirst(), "id");
        db.update("update resident_rosters set version=version+1 where id=?", roster);
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,after_state) values (?,'ROSTER_MANUAL_CREATE','roster_entry',?,?,'ACTIVE')", actor, Long.toString(entry), org);
        return Map.of("id", entry, "status", "ACTIVE");
    }
}
