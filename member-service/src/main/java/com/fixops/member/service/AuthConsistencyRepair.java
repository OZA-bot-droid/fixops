package com.fixops.member.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.UUID;
import java.util.Set;

/** Fail closed. Never recreates an active Redis key. One DB transaction per SID. */
@Service
@ConditionalOnProperty(name="fixops.auth.consistency.repair.enabled", havingValue="true")
public class AuthConsistencyRepair {
    private static final String PREFIX="fixops:auth:active:";
    private static final Set<String> SUPPORTED=Set.of("ACTIVE_REDIS_MISSING", "REVOKED_REDIS_ACTIVE", "EXPIRED_REDIS_ACTIVE", "REDIS_OWNER_MISMATCH");
    // Return 1 only if the original condition still holds. Check and delete atomically in Redis.
    private static final DefaultRedisScript<Long> CHECK = new DefaultRedisScript<>("""
        local typ=redis.call('TYPE',KEYS[1]).ok
        if ARGV[1]=='ACTIVE_REDIS_MISSING' then
          if typ=='none' then return 1 else return 0 end
        end
        if typ=='none' then return 0 end
        if ARGV[1]=='REDIS_OWNER_MISMATCH' then
          if typ~='string' or redis.call('GET',KEYS[1])==ARGV[2] then return 0 end
        end
        redis.call('DEL',KEYS[1]); return 1
        """, Long.class);
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final TransactionTemplate tx;
    public AuthConsistencyRepair(JdbcTemplate db, StringRedisTemplate redis, PlatformTransactionManager manager) {
        this.db=db; this.redis=redis; this.tx=new TransactionTemplate(manager);
        this.tx.setTimeout(10);
    }
    static boolean supports(String code) { return SUPPORTED.contains(code); }
    public boolean repair(String sid, String code) {
        if (!supports(code)) return false;
        UUID id;
        try { id=UUID.fromString(sid); if (!id.toString().equals(sid)) return false; }
        catch (IllegalArgumentException ex) { return false; }
        return Boolean.TRUE.equals(tx.execute(status -> {
            // Lock the same row as login activation, refresh and existing revocation.
            var rows=db.query("""
                SELECT member_id, revoked, expires_at <= clock_timestamp() AS expired,
                       created_at <= clock_timestamp()-interval '60 seconds' AS old_enough,
                       expires_at > clock_timestamp()+interval '10 seconds' AS away_from_expiry
                FROM auth_sessions WHERE id=? FOR UPDATE
                """, (rs,n)->new State(rs.getLong(1),rs.getBoolean(2),rs.getBoolean(3),rs.getBoolean(4),rs.getBoolean(5)),id);
            if (rows.isEmpty()) return false;
            State s=rows.getFirst();
            if (!eligible(code,s)) return false;
            Long confirmed=redis.execute(CHECK,List.of(PREFIX+id),code,Long.toString(s.memberId()));
            if (confirmed==null || (confirmed!=0L && confirmed!=1L)) throw new IllegalStateException("Redis repair check unavailable");
            if (confirmed==0L) return false;
            db.update("UPDATE auth_sessions SET revoked=true, revoked_at=coalesce(revoked_at,clock_timestamp()) WHERE id=?",id);
            db.update("UPDATE refresh_sessions SET revoked=true WHERE auth_session_id=? AND NOT revoked",id);
            db.update("INSERT INTO auth_session_repair_audit(session_id,reason) VALUES (?,?)",id,code);
            return true;
        }));
    }
    record State(long memberId,boolean revoked,boolean expired,boolean oldEnough,boolean awayFromExpiry) {}
    static boolean eligible(String code, State s) {
        return switch(code) {
            case "ACTIVE_REDIS_MISSING", "REDIS_OWNER_MISMATCH" -> !s.revoked() && !s.expired() && s.oldEnough() && s.awayFromExpiry();
            case "REVOKED_REDIS_ACTIVE" -> s.revoked();
            case "EXPIRED_REDIS_ACTIVE" -> !s.revoked() && s.expired();
            default -> false;
        };
    }
}
