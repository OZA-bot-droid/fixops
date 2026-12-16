package com.fixops.member.web;

import com.fixops.member.service.NotificationService;
import com.fixops.member.service.RequestRateLimiter;
import java.util.Map;
import java.util.UUID;
import com.fixops.member.service.HouseholdAuthorizationService;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/members/me/notifications")
public class NotificationController {
    private final NotificationService service;
    private final RequestRateLimiter limiter;
    @org.springframework.beans.factory.annotation.Autowired
    private com.fixops.member.notification.NotificationV4PublicInbox v4;
    private boolean v4Enabled(){return v4!=null&&v4.enabled();}
    public NotificationController(NotificationService service, RequestRateLimiter limiter) { this.service=service; this.limiter=limiter; }
    @org.springframework.beans.factory.annotation.Autowired
    private HouseholdAuthorizationService households;
    @org.springframework.beans.factory.annotation.Autowired
    private com.fixops.member.notification.NotificationV4ExtraInbox extra;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.fixops.member.notification.NotificationLegacyNameClient legacyNames;
    private NotificationService.Page named(JwtAuthenticationToken token,long member,long org,Long complex,NotificationService.Page page){
        return legacyNames==null?page:legacyNames.enrich(token,member,org,complex,page);
    }
    private boolean householdV4(){return extra!=null&&extra.householdEnabled();}
    private ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private boolean household(JwtAuthenticationToken token){
        Object type=token.getToken().getClaims().getOrDefault("account_type","PERSONAL");
        if("HOUSEHOLD".equals(type))return true;
        if(!"PERSONAL".equals(type)||token.getToken().hasClaim("occupancy_version"))throw denied();
        return false;
    }
    private HouseholdAuthorizationService.Scope householdScope(JwtAuthenticationToken token,long member,long org,Long complex){
        Object raw=token.getToken().getClaims().get("occupancy_version");
        if(!(raw instanceof Integer||raw instanceof Long))throw denied();
        UUID sid;
        try{sid=UUID.fromString(token.getToken().getClaimAsString("sid"));}
        catch(IllegalArgumentException|NullPointerException ex){throw denied();}
        var scope=households.requireSession(member,sid,((Number)raw).longValue());
        if(scope.organizationId()!=org||complex==null||scope.complexId()!=complex)throw denied();
        return scope;
    }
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
        long member=actor(token,organizationId,complexId);
        if(household(token)){
            var scope=householdScope(token,member,organizationId,complexId);
            var page=householdV4()?extra.householdList(token,scope,UUID.fromString(token.getToken().getClaimAsString("sid")),before,size,unreadOnly):service.listHousehold(scope,before,size,unreadOnly);
            page=named(token,member,organizationId,complexId,page);
            if(!scope.equals(householdScope(token,member,organizationId,complexId)))throw denied();
            return ok(page);
        }
        return ok(named(token,member,organizationId,complexId,v4Enabled()?v4.list(token,member,organizationId,complexId,before,size,unreadOnly):service.list(member,organizationId,complexId,before,size,unreadOnly)));
    }
    @GetMapping("/unread-count")
    public ResponseEntity<Map<String,Object>> count(@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        long member=actor(token,organizationId,complexId);
        if(household(token)){
            var scope=householdScope(token,member,organizationId,complexId);
            long count=householdV4()?extra.householdCount(token,scope,UUID.fromString(token.getToken().getClaimAsString("sid"))):service.unreadHousehold(scope);
            if(!scope.equals(householdScope(token,member,organizationId,complexId)))throw denied();
            return ok(Map.of("count",count));
        }
        return ok(Map.of("count",v4Enabled()?v4.count(token,member,organizationId,complexId):service.unread(member,organizationId,complexId)));
    }
    @PatchMapping("/read-all")
    public ResponseEntity<Map<String,Object>> readAll(@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        long member=actor(token,organizationId,complexId);
        limiter.check("notification-read-all",Long.toString(member),6,60);
        if(household(token)){
            var scope=householdScope(token,member,organizationId,complexId);
            return ok(Map.of("updated",householdV4()?extra.householdReadAll(token,scope,UUID.fromString(token.getToken().getClaimAsString("sid"))):service.markAllReadHousehold(scope,UUID.fromString(token.getToken().getClaimAsString("sid")))));
        }
        return ok(Map.of("updated",v4Enabled()?v4.readAll(token,member,organizationId,complexId):service.markAllRead(member,organizationId,complexId)));
    }
    @PatchMapping("/{id}/read")
    public ResponseEntity<Map<String,Object>> read(@PathVariable long id,@RequestParam long organizationId,@RequestParam(required=false) Long complexId,JwtAuthenticationToken token){
        if(id<=0)throw invalid();
        long member=actor(token,organizationId,complexId);
        if(household(token)){
            var scope=householdScope(token,member,organizationId,complexId);
            if(householdV4())extra.householdRead(token,scope,UUID.fromString(token.getToken().getClaimAsString("sid")),id);
            else service.markReadHousehold(scope,UUID.fromString(token.getToken().getClaimAsString("sid")),id);
        }else if(v4Enabled())v4.read(token,member,organizationId,complexId,id);
        else service.markRead(member,organizationId,complexId,id);
        return ok(Map.of("id",Long.toString(id),"read",true));
    }
}
