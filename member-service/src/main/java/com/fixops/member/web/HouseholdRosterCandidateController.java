package com.fixops.member.web;

import com.fixops.member.service.HouseholdRosterCandidateService;
import com.fixops.member.service.RequestRateLimiter;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/organizations/{org}/complexes/{complex}/household-accounts/{member}/roster-candidates")
public class HouseholdRosterCandidateController {
    private final HouseholdRosterCandidateService service;
    private final RequestRateLimiter limiter;
    public HouseholdRosterCandidateController(HouseholdRosterCandidateService service,RequestRateLimiter limiter){
        this.service=service;this.limiter=limiter;
    }
    @GetMapping
    public ResponseEntity<Map<String,Object>> find(@PathVariable long org,@PathVariable long complex,@PathVariable long member,
                                                   JwtAuthenticationToken token){
        if(org<=0||complex<=0||member<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        if(token==null||!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))||token.getToken().hasClaim("occupancy_version"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        long actor;
        try{actor=Long.parseLong(token.getName());if(actor<=0)throw new NumberFormatException();}
        catch(NumberFormatException ex){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
        limiter.check("household-roster-candidates",Long.toString(actor),30,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.find(actor,org,complex,member)));
    }
}
