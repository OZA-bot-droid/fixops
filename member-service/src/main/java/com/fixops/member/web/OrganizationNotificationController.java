package com.fixops.member.web;
import com.fixops.member.notification.OrganizationNotificationInbox;
import com.fixops.member.service.RequestRateLimiter;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/members/me/notifications/organization")
public class OrganizationNotificationController {
    private final OrganizationNotificationInbox inbox;
    private final RequestRateLimiter limiter;
    public OrganizationNotificationController(OrganizationNotificationInbox inbox,RequestRateLimiter limiter){this.inbox=inbox;this.limiter=limiter;}
    private ResponseEntity<Map<String,Object>> ok(Object value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(value));}
    private void rate(JwtAuthenticationToken a){limiter.check("organization-notification-api",a.getName(),120,60);}
    @GetMapping public ResponseEntity<Map<String,Object>> list(@RequestParam(required=false) Long before,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="false") boolean unreadOnly,JwtAuthenticationToken a){rate(a);return ok(inbox.list(a,before,size,unreadOnly));}
    @GetMapping("/unread-count") public ResponseEntity<Map<String,Object>> count(JwtAuthenticationToken a){rate(a);return ok(Map.of("count",inbox.count(a)));}
    @PatchMapping("/read-all") public ResponseEntity<Map<String,Object>> readAll(JwtAuthenticationToken a){rate(a);limiter.check("organization-notification-read-all",a.getName(),6,60);return ok(Map.of("updated",inbox.read(a,null)));}
    @PatchMapping("/{id}/read") public ResponseEntity<Map<String,Object>> read(@PathVariable long id,JwtAuthenticationToken a){rate(a);inbox.read(a,id);return ok(Map.of("id",Long.toString(id),"read",true));}
}
