package com.fixops.member.web;

import com.fixops.member.service.HouseholdProfileReadService;
import com.fixops.member.service.RequestRateLimiter;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/organizations/{org}/complexes/{complex}/household-accounts/{member}/profile")
public class HouseholdProfileReadController {
    private final HouseholdProfileReadService service;
    private final RequestRateLimiter limiter;
    public HouseholdProfileReadController(HouseholdProfileReadService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    @GetMapping
    public ResponseEntity<Map<String,Object>> read(@PathVariable long org,@PathVariable long complex,@PathVariable long member,
        @RequestParam String occupancyVersion,JwtAuthenticationToken user){
        if(org<=0||complex<=0||member<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        if(user==null||!"PERSONAL".equals(user.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||user.getToken().hasClaim("occupancy_version"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        long actor;
        try {actor=Long.parseLong(user.getName());if(actor<=0)throw new NumberFormatException();}
        catch(NumberFormatException ex){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
        limiter.check("household-profile-read",Long.toString(actor),30,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.read(actor,org,complex,member,occupancyVersion)));
    }
}
