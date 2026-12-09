package com.fixops.gateway.security;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import java.util.UUID;

@Service
public class SessionValidator {
    private final ReactiveStringRedisTemplate redis;
    public SessionValidator(ReactiveStringRedisTemplate redis) { this.redis = redis; }

    // Household sessions have an independent, occupancy-scoped Redis identity.
    Mono<Boolean> isHouseholdActive(Jwt jwt){
        if(!"HOUSEHOLD".equals(jwt.getClaims().get("account_type")) ||
           !Boolean.FALSE.equals(jwt.getClaims().get("platform_admin")) ||
           jwt.hasClaim("email")) return Mono.just(false);
        Object raw=jwt.getClaims().get("occupancy_version");
        if(!(raw instanceof Integer || raw instanceof Long))return Mono.just(false);
        long version=((Number)raw).longValue();
        String sid=jwt.getClaimAsString("sid");
        String subject=jwt.getSubject();
        if(version<=0||sid==null||subject==null)return Mono.just(false);
        try{
            if(!UUID.fromString(sid).toString().equals(sid)||Long.parseLong(subject)<=0||
                !Long.toString(Long.parseLong(subject)).equals(subject))return Mono.just(false);
        }catch(IllegalArgumentException ex){return Mono.just(false);}
        String expected="HOUSEHOLD:"+subject+":"+version;
        return redis.opsForValue().get("fixops:auth:active:"+sid).map(expected::equals).defaultIfEmpty(false);
    }

    public Mono<Boolean> isActive(Jwt jwt) {
        // Personal validation must never accept household or occupancy-scoped tokens.
        if(!"PERSONAL".equals(jwt.getClaims().getOrDefault("account_type","PERSONAL")) || jwt.hasClaim("occupancy_version")) return Mono.just(false);
        String sid = jwt.getClaimAsString("sid");
        if (sid == null || jwt.getSubject() == null) return Mono.just(false);
        try { UUID.fromString(sid); }
        catch (IllegalArgumentException ex) { return Mono.just(false); }
        return redis.opsForValue().get("fixops:auth:active:" + sid)
                .map(jwt.getSubject()::equals).defaultIfEmpty(false);
    }
}
