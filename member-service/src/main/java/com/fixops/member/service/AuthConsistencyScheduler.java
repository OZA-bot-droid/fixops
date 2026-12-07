package com.fixops.member.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.fixops.member.service.AuthConsistencyInspector.*;

/** Opt-in monitoring only: no session mutation, repair, or new public endpoints. */
@Component
@EnableScheduling
@ConditionalOnProperty(name="fixops.auth.consistency.enabled", havingValue="true")
public class AuthConsistencyScheduler {
    private static final Logger log = LoggerFactory.getLogger(AuthConsistencyScheduler.class);
    private static final String PREFIX = "fixops:auth:active:";
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final int maxRows;
    private final long graceMs, toleranceMs, budgetNanos;
    private Set<Finding> previous = Set.of();
    private final ObjectProvider<AuthConsistencyRepair> repairs;

    public AuthConsistencyScheduler(DataSource dataSource, StringRedisTemplate redis,
            ObjectProvider<AuthConsistencyRepair> repairs,
            @Value("${fixops.auth.consistency.max-rows:20000}") int maxRows,
            @Value("${fixops.auth.consistency.grace-ms:60000}") long graceMs,
            @Value("${fixops.auth.consistency.ttl-tolerance-ms:10000}") long toleranceMs,
            @Value("${fixops.auth.consistency.budget-ms:30000}") long budgetMs) {
        if (maxRows < 1 || maxRows > 100000 || graceMs < 0 || graceMs > 3600000 ||
                toleranceMs < 0 || toleranceMs > 600000 || budgetMs < 1000 || budgetMs > 120000)
            throw new IllegalArgumentException("Invalid auth consistency monitor bounds");
        this.db = new JdbcTemplate(dataSource);
        this.db.setQueryTimeout(10);
        this.redis = redis;
        this.repairs = repairs;
        this.maxRows = maxRows; this.graceMs = graceMs; this.toleranceMs = toleranceMs;
        this.budgetNanos = TimeUnit.MILLISECONDS.toNanos(budgetMs);
    }

    @Scheduled(initialDelayString="${fixops.auth.consistency.initial-delay-ms:60000}",
               fixedDelayString="${fixops.auth.consistency.interval-ms:300000}")
    public synchronized void check() {
        long start = System.nanoTime();
        try {
            Map<String, Session> sessions = readDb();
            checkBudget(start);
            Map<String, RedisEntry> keys = readRedis(start);
            // Redis readings happen after the DB snapshot; bound the observation window.
            // Abort slow runs instead of claiming a clean result from a partial scan.
            checkBudget(start);
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start) > Math.max(1000,toleranceMs))
                throw new IllegalStateException("Snapshot window exceeded TTL tolerance");
            Set<Finding> findings = inspect(sessions, keys, graceMs, toleranceMs);
            Set<Finding> persistent = new HashSet<>(findings);
            persistent.retainAll(previous);
            Set<Finding> resolved = new HashSet<>(previous);
            resolved.removeAll(findings);
            previous = findings;
            repairPersistent(persistent);
            var summary = findings.stream().collect(Collectors.groupingBy(Finding::code, TreeMap::new, Collectors.counting()));
            var repeated = persistent.stream().collect(Collectors.groupingBy(Finding::code, TreeMap::new, Collectors.counting()));
            // Do not log SID, member ID, Redis values, passwords, or raw exception messages.
            if (persistent.stream().anyMatch(Finding::critical))
                log.error("AUTH_CONSISTENCY status=ISSUES db={} redis={} persistent={} findings={} resolved={}", sessions.size(),keys.size(),repeated,summary,resolved.size());
            else if (!findings.isEmpty())
                log.warn("AUTH_CONSISTENCY status={} db={} redis={} persistent={} findings={} resolved={}",persistent.isEmpty()?"RECHECK":"ISSUES",sessions.size(),keys.size(),repeated,summary,resolved.size());
            else
                log.info("AUTH_CONSISTENCY status=PASS db={} redis={} resolved={}",sessions.size(),keys.size(),resolved.size());
        } catch (Exception ex) {
            previous = Set.of(); // failed scan breaks the consecutive-observation chain
            log.warn("AUTH_CONSISTENCY status=CHECK_FAILED type={}", ex.getClass().getSimpleName());
        }
    }

    private void repairPersistent(Set<Finding> persistent) {
        AuthConsistencyRepair repair = repairs.getIfAvailable();
        if (repair == null) return;
        int completed = 0, skipped = 0, attempted = 0;
        Set<String> handled = new HashSet<>();
        for (Finding f : persistent.stream().sorted(Comparator.comparing(Finding::sid).thenComparing(Finding::code)).toList()) {
            if (!AuthConsistencyRepair.supports(f.code()) || handled.contains(f.sid())) continue;
            if (attempted >= 10) break;
            attempted++;
            try {
                if (repair.repair(f.sid(), f.code())) { completed++; handled.add(f.sid()); }
                else skipped++;
            } catch (Exception ex) {
                log.warn("AUTH_CONSISTENCY_REPAIR status=FAILED completed={} type={}", completed, ex.getClass().getSimpleName());
                previous = Set.of();
                return;
            }
        }
        if (attempted > 0) log.info("AUTH_CONSISTENCY_REPAIR completed={} skipped={}",completed,skipped);
    }

    private Map<String, Session> readDb() {
        // Single SELECT uses a consistent PostgreSQL statement snapshot; no row locks or writes.
        String sql = """
            WITH bounded AS (
                SELECT id, member_id, revoked, revoked_at, created_at, expires_at
                FROM auth_sessions ORDER BY id LIMIT ?
            )
            SELECT a.id::text AS sid, a.member_id, a.revoked,
                   a.revoked_at IS NOT NULL AS revoked_at_present,
                   (EXTRACT(EPOCH FROM (now()-a.created_at))*1000)::bigint AS age_ms,
                   (EXTRACT(EPOCH FROM (a.expires_at-now()))*1000)::bigint AS remaining_ms,
                   COUNT(r.id) FILTER (WHERE NOT r.revoked AND r.expires_at>now()) AS active_tokens,
                   COUNT(r.id) FILTER (WHERE NOT r.revoked) AS unrevoked_tokens,
                   COUNT(r.id) FILTER (WHERE r.member_id<>a.member_id) AS wrong_owner_tokens,
                   COUNT(r.id) FILTER (WHERE r.expires_at>a.expires_at) AS overlong_tokens
            FROM bounded a LEFT JOIN refresh_sessions r ON r.auth_session_id=a.id
            GROUP BY a.id,a.member_id,a.revoked,a.revoked_at,a.created_at,a.expires_at
            """;
        var rows = db.query(sql, (rs,n) -> new Session(rs.getString("sid"),rs.getLong("member_id"),
                rs.getBoolean("revoked"),rs.getBoolean("revoked_at_present"),rs.getLong("age_ms"),
                rs.getLong("remaining_ms"),rs.getLong("active_tokens"),rs.getLong("unrevoked_tokens"),
                rs.getLong("wrong_owner_tokens"),rs.getLong("overlong_tokens")), maxRows+1);
        if (rows.size()>maxRows) throw new IllegalStateException("DB scan limit exceeded");
        Map<String, Session> result = new HashMap<>();
        for (Session s : rows) result.put(s.sid(),s);
        return result;
    }

    private Map<String, RedisEntry> readRedis(long start) {
        Map<String, RedisEntry> result = new HashMap<>();
        Set<String> seen = new HashSet<>();
        try (var cursor = redis.scan(ScanOptions.scanOptions().match(PREFIX+"*").count(200).build())) {
            while (cursor.hasNext()) {
                checkBudget(start);
                String key = cursor.next();
                if (!seen.add(key)) continue;
                if (seen.size()>maxRows) throw new IllegalStateException("Redis scan limit exceeded");
                DataType type = redis.type(key);
                if (type == null) throw new IllegalStateException("Redis type unavailable");
                if (type == DataType.NONE) continue;
                boolean wrongType = type != DataType.STRING;
                String owner = wrongType ? null : redis.opsForValue().get(key);
                Long ttl = redis.getExpire(key, TimeUnit.MILLISECONDS);
                if (ttl == null) throw new IllegalStateException("Redis TTL unavailable");
                if (ttl == -2 || (!wrongType && owner == null)) continue;
                if (ttl < -2) throw new IllegalStateException("Invalid Redis TTL");
                String sid = key.substring(PREFIX.length());
                result.put(sid,new RedisEntry(sid,owner,ttl,wrongType));
            }
        }
        return result;
    }
    private void checkBudget(long start) {
        if (System.nanoTime()-start > budgetNanos) throw new IllegalStateException("Scan time budget exceeded");
    }
}
