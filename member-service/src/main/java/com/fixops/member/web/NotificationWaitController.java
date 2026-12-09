package com.fixops.member.web;

import com.fixops.member.notification.NotificationWaitRegistry;
import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.HouseholdAuthorizationService;
import com.fixops.member.service.RequestRateLimiter;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/members/me/notifications")
public class NotificationWaitController {
    private final NotificationWaitRegistry registry;
    private final AuthSessionCache sessions;
    private final RequestRateLimiter limiter;
    @org.springframework.beans.factory.annotation.Autowired
    private HouseholdAuthorizationService households;
    public NotificationWaitController(NotificationWaitRegistry registry,AuthSessionCache sessions,RequestRateLimiter limiter){this.registry=registry;this.sessions=sessions;this.limiter=limiter;}
    @GetMapping("/wait")
    public DeferredResult<ResponseEntity<Map<String,Object>>> waitForChange(JwtAuthenticationToken auth){
        final long member; final UUID sid;
        try {member=Long.parseLong(auth.getName());sid=UUID.fromString(auth.getToken().getClaimAsString("sid"));}
        catch(IllegalArgumentException|NullPointerException ex){throw unauthorized();}
        Instant expiry=auth.getToken().getExpiresAt();
        if(member<=0||expiry==null||!expiry.isAfter(Instant.now()))throw unauthorized();
        Object type=auth.getToken().getClaims().getOrDefault("account_type","PERSONAL");
        final Long version;
        if("HOUSEHOLD".equals(type)){
            Object raw=auth.getToken().getClaims().get("occupancy_version");
            if(!(raw instanceof Integer||raw instanceof Long))throw unauthorized();
            version=((Number)raw).longValue();
            if(version<=0)throw unauthorized();
        }else{
            if(!"PERSONAL".equals(type)||auth.getToken().hasClaim("occupancy_version"))throw unauthorized();
            version=null;
        }
        limiter.check("notification-wait",Long.toString(member),60,60);
        if(!active(member,sid,version))throw unauthorized();
        // No request-provided recipient/scope; only generic invalidation, not notification contents.
        long timeout=Math.min(20000,Math.max(1,expiry.toEpochMilli()-System.currentTimeMillis()));
        var result=new DeferredResult<ResponseEntity<Map<String,Object>>>(timeout);
        var registration=registry.register(member,version,()->finish(result,member,sid,expiry,version,true));
        if(registration==null)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED");
        result.onCompletion(registration::close);
        result.onTimeout(()->{registration.close();finish(result,member,sid,expiry,version,false);});
        result.onError(error->registration.close());
        return result;
    }
    private void finish(DeferredResult<ResponseEntity<Map<String,Object>>> result,long member,UUID sid,Instant expiry,Long version,boolean changed){
        if(result.isSetOrExpired())return;
        try {
            if(!expiry.isAfter(Instant.now())||!active(member,sid,version)) {result.setErrorResult(unauthorized());return;}
            result.setResult(ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(Map.of("changed",changed))));
        } catch(ResponseStatusException ex){result.setErrorResult(unauthorized());}
        catch(DataAccessException ex){result.setErrorResult(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SESSION_STORE_UNAVAILABLE"));}
        catch(RuntimeException ex){result.setErrorResult(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR"));}
    }
    private boolean active(long member,UUID sid,Long version){
        if(version==null)return sessions.isActive(sid,member);
        if(!sessions.isHouseholdActive(sid,member,version))return false;
        households.requireSession(member,sid,version);
        return true;
    }
    private static ResponseStatusException unauthorized(){return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_NOT_ACTIVE");}
}
