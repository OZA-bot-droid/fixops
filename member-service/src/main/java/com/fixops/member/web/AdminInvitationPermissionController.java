package com.fixops.member.web;

import com.fixops.member.service.AdminInvitationPermissionService;
import com.fixops.member.service.RequestRateLimiter;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/organizations/{org}")
public class AdminInvitationPermissionController {
    private final AdminInvitationPermissionService service;
    private final RequestRateLimiter limiter;
    public AdminInvitationPermissionController(AdminInvitationPermissionService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    private long actor(JwtAuthenticationToken token){
        if(token==null||!"PERSONAL".equals(token.getToken().getClaimAsString("account_type"))||token.getToken().hasClaim("occupancy_version"))throw denied();
        try{long id=Long.parseLong(token.getName());if(id>0)return id;}catch(NumberFormatException ignored){}
        throw denied();
    }
    private ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private ResponseEntity<Map<String,Object>> ok(Map<String,Object> value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(value));}
    @GetMapping("/admin-permission-catalog")
    public ResponseEntity<Map<String,Object>> catalog(@PathVariable long org,JwtAuthenticationToken user){long id=actor(user);limiter.check("admin-permission-read",Long.toString(id),30,60);return ok(service.catalog(org,id));}
    @GetMapping("/admin-invitations/{invitation}/permissions")
    public ResponseEntity<Map<String,Object>> read(@PathVariable long org,@PathVariable long invitation,JwtAuthenticationToken user){long id=actor(user);limiter.check("admin-permission-read",Long.toString(id),30,60);return ok(service.read(org,id,invitation));}
    @PatchMapping("/admin-invitations/{invitation}/permissions")
    public ResponseEntity<Map<String,Object>> replace(@PathVariable long org,@PathVariable long invitation,@RequestBody AdminInvitationPermissionService.Change request,JwtAuthenticationToken user){long id=actor(user);limiter.check("admin-permission-write",Long.toString(id),10,60);return ok(service.replace(org,id,invitation,request));}
}
