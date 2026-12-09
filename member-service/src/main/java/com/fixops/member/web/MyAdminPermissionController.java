package com.fixops.member.web;

import com.fixops.member.service.MyAdminPermissionService;
import com.fixops.member.service.RequestRateLimiter;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/organizations/{org}/admin-permissions/mine")
public class MyAdminPermissionController {
    private final MyAdminPermissionService service;
    private final RequestRateLimiter limiter;
    public MyAdminPermissionController(MyAdminPermissionService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    @GetMapping
    public ResponseEntity<Map<String,Object>> read(@PathVariable long org,JwtAuthenticationToken token){
        if(token==null||!"PERSONAL".equals(token.getToken().getClaimAsString("account_type"))||token.getToken().hasClaim("occupancy_version"))throw denied();
        long actor;
        try{actor=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(actor<=0||org<=0)throw denied();
        limiter.check("my-admin-permissions",Long.toString(actor),60,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.read(org,actor)));
    }
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
}
