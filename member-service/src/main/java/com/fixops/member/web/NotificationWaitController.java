package com.fixops.member.web;

import com.fixops.member.notification.NotificationWaitRegistry;
import com.fixops.member.service.AuthSessionCache;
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
    public NotificationWaitController(NotificationWaitRegistry registry,AuthSessionCache sessions,RequestRateLimiter limiter){this.registry=registry;this.sessions=sessions;this.limiter=limiter;}
    @GetMapping("/wait")
    public DeferredResult<ResponseEntity<Map<String,Object>>> waitForChange(JwtAuthenticationToken auth){
        final long member; final UUID sid;
        try {member=Long.parseLong(auth.getName());sid=UUID.fromString(auth.getToken().getClaimAsString("sid"));}
        catch(IllegalArgumentException|NullPointerException ex){throw unauthorized();}
        Instant expiry=auth.getToken().getExpiresAt();
        if(member<=0||expiry==null||!expiry.isAfter(Instant.now()))throw unauthorized();
        limiter.check("notification-wait",Long.toString(member),60,60);
        // No request-provided recipient/scope; only generic invalidation, not notification contents.
        long timeout=Math.min(20000,Math.max(1,expiry.toEpochMilli()-System.currentTimeMillis()));
        var result=new DeferredResult<ResponseEntity<Map<String,Object>>>(timeout);
        var registration=registry.register(member,()->finish(result,member,sid,expiry,true));
        if(registration==null)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED");
        result.onCompletion(registration::close);
        result.onTimeout(()->{registration.close();finish(result,member,sid,expiry,false);});
        result.onError(error->registration.close());
        return result;
    }
    private void finish(DeferredResult<ResponseEntity<Map<String,Object>>> result,long member,UUID sid,Instant expiry,boolean changed){
        if(result.isSetOrExpired())return;
        try {
            if(!expiry.isAfter(Instant.now())||!sessions.isActive(sid,member)) {result.setErrorResult(unauthorized());return;}
            result.setResult(ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(Map.of("changed",changed))));
        } catch(DataAccessException ex){result.setErrorResult(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SESSION_STORE_UNAVAILABLE"));}
        catch(RuntimeException ex){result.setErrorResult(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR"));}
    }
    private static ResponseStatusException unauthorized(){return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_NOT_ACTIVE");}
}
