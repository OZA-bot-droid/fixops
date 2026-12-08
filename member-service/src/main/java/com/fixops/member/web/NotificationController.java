package com.fixops.member.web;

import com.fixops.member.service.NotificationService;
import com.fixops.member.service.RequestRateLimiter;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/members/me/notifications")
public class NotificationController {
    private final NotificationService service;
    private final RequestRateLimiter limiter;
    public NotificationController(NotificationService service, RequestRateLimiter limiter) { this.service=service; this.limiter=limiter; }
    private long actor(JwtAuthenticationToken token, long org, Long complex) {
        if(org<=0 || (complex!=null && complex<=0)) throw invalid();
        long actor=Long.parseLong(token.getName());
        limiter.check("notification-api",Long.toString(actor),120,60);
        return actor;
    }
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private ResponseEntity<Map<String,Object>> ok(Object data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));}
    @GetMapping
    public ResponseEntity<Map<String,Object>> list(@RequestParam long organizationId,@RequestParam(required=false) Long complexId,
        @RequestParam(required=false) Long before,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="false") boolean unreadOnly,JwtAuthenticationToken token){
        if(size<1||size>50||(before!=null&&before<=0))throw invalid();
        return ok(service.list(actor(token,organizationId,complexId),organizationId,complexId,before,size,unreadOnly));
    }
    @GetMapping("/unread-count")
    public ResponseEntity<Map<String,Object>> count(@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        return ok(Map.of("count",service.unread(actor(token,organizationId,complexId),organizationId,complexId)));
    }
    @PatchMapping("/read-all")
    public ResponseEntity<Map<String,Object>> readAll(@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        long member=actor(token,organizationId,complexId);
        limiter.check("notification-read-all",Long.toString(member),6,60);
        return ok(Map.of("updated",service.markAllRead(member,organizationId,complexId)));
    }
    @PatchMapping("/{id}/read")
    public ResponseEntity<Map<String,Object>> read(@PathVariable long id,@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        if(id<=0)throw invalid();
        service.markRead(actor(token,organizationId,complexId),organizationId,complexId,id);
        return ok(Map.of("id",Long.toString(id),"read",true));
    }
}
