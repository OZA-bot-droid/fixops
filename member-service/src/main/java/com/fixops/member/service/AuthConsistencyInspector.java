package com.fixops.member.service;

import java.util.*;

/** Pure, read-only classification. SID values are for in-memory correlation only. */
final class AuthConsistencyInspector {
    record Session(String sid, long memberId, boolean revoked, boolean revokedAtPresent,
                   long ageMs, long remainingMs, long activeTokens, long unrevokedTokens,
                   long wrongOwnerTokens, long overlongTokens) {}
    record RedisEntry(String keySuffix, String owner, long ttlMs, boolean wrongType) {}
    record Finding(String sid, String code, boolean critical) {}
    private AuthConsistencyInspector() {}

    static Set<Finding> inspect(Map<String, Session> db, Map<String, RedisEntry> redis,
                                long graceMs, long toleranceMs) {
        Set<Finding> findings = new HashSet<>();
        for (Session s : db.values()) {
            boolean active = !s.revoked() && s.remainingMs() > 0;
            RedisEntry r = redis.get(s.sid());
            if (active && r == null && s.ageMs() >= graceMs && s.remainingMs() > toleranceMs)
                add(findings, s.sid(), "ACTIVE_REDIS_MISSING", false);
            if (s.revoked() != s.revokedAtPresent()) add(findings, s.sid(), "REVOKED_TIMESTAMP_MISMATCH", false);
            if (active && s.activeTokens() != 1) add(findings, s.sid(), "ACTIVE_TOKEN_COUNT", s.activeTokens() > 1);
            if (s.revoked() && s.unrevokedTokens() > 0) add(findings, s.sid(), "REVOKED_TOKEN_NOT_REVOKED", true);
            if (!s.revoked() && s.remainingMs() <= 0 && s.activeTokens() > 0)
                add(findings, s.sid(), "EXPIRED_SESSION_ACTIVE_TOKEN", true);
            if (s.wrongOwnerTokens() > 0) add(findings, s.sid(), "TOKEN_OWNER_MISMATCH", true);
            if (s.overlongTokens() > 0) add(findings, s.sid(), "TOKEN_EXPIRY_EXCEEDS_SESSION", true);
        }
        for (RedisEntry r : redis.values()) {
            String sid = r.keySuffix();
            if (!canonicalUuid(sid)) { add(findings, sid, "MALFORMED_REDIS_KEY", true); continue; }
            Session s = db.get(sid);
            if (s == null) add(findings, sid, "REDIS_ORPHAN", true);
            if (r.wrongType()) add(findings, sid, "REDIS_WRONG_TYPE", true);
            if (r.ttlMs() == -1) add(findings, sid, "REDIS_NO_EXPIRY", true);
            if (s == null) continue;
            if (s.revoked()) add(findings, sid, "REVOKED_REDIS_ACTIVE", true);
            else if (s.remainingMs() < -toleranceMs) add(findings, sid, "EXPIRED_REDIS_ACTIVE", true);
            if (!r.wrongType() && !Long.toString(s.memberId()).equals(r.owner()))
                add(findings, sid, "REDIS_OWNER_MISMATCH", true);
            if (r.ttlMs() >= 0 && Math.abs(r.ttlMs() - s.remainingMs()) > toleranceMs)
                add(findings, sid, "TTL_MISMATCH", false);
        }
        return Set.copyOf(findings);
    }
    private static void add(Set<Finding> f, String sid, String code, boolean critical) {
        f.add(new Finding(sid, code, critical));
    }
    private static boolean canonicalUuid(String value) {
        try { return UUID.fromString(value).toString().equals(value); }
        catch (IllegalArgumentException ex) { return false; }
    }
}
