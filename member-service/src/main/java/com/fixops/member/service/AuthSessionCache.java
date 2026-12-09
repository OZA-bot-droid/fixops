package com.fixops.member.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class AuthSessionCache {
    private final StringRedisTemplate redis;

    public AuthSessionCache(StringRedisTemplate redis) { this.redis = redis; }

    private String key(UUID sid) { return "fixops:auth:active:" + sid; }

    public void activate(UUID sid, Long memberId, Instant expiresAt) {
        Duration ttl = Duration.between(Instant.now(), expiresAt);
        if (ttl.isZero() || ttl.isNegative()) throw new IllegalStateException("Expired session");
        redis.opsForValue().set(key(sid), memberId.toString(), ttl);
    }

    public boolean isActive(UUID sid, Long memberId) {
        return memberId.toString().equals(redis.opsForValue().get(key(sid)));
    }

    // Future household sessions use a distinct value namespace, never a personal member ID.
    public void activateHousehold(UUID sid, Long memberId, long version, Instant expiresAt) {
        if(version<=0||memberId==null||memberId<=0)throw new IllegalArgumentException("Invalid occupancy scope");
        Duration ttl=Duration.between(Instant.now(),expiresAt);
        if(ttl.isZero()||ttl.isNegative())throw new IllegalStateException("Expired session");
        redis.opsForValue().set(key(sid),"HOUSEHOLD:"+memberId+":"+version,ttl);
    }

    public boolean isHouseholdActive(UUID sid,Long memberId,long version){
        return version>0&&memberId!=null&&memberId>0&&("HOUSEHOLD:"+memberId+":"+version).equals(redis.opsForValue().get(key(sid)));
    }

    public void revoke(UUID sid) { redis.delete(key(sid)); }
}
