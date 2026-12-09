package com.fixops.member.web;

import com.fixops.member.service.HouseholdProfileLinkService;
import com.fixops.member.service.RequestRateLimiter;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/organizations/{org}/complexes/{complex}/household-accounts/{member}/profile/roster")
public class HouseholdProfileLinkController {
    private final HouseholdProfileLinkService service;
    private final RequestRateLimiter limiter;
    public HouseholdProfileLinkController(HouseholdProfileLinkService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    @PostMapping
    public ResponseEntity<Map<String,Object>> link(@PathVariable long org,@PathVariable long complex,@PathVariable long member,
        @RequestBody HouseholdProfileLinkService.Request request,JwtAuthenticationToken user){
        long actor=Long.parseLong(user.getName());
        limiter.check("household-profile-link",Long.toString(actor),10,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.link(actor,org,complex,member,request)));
    }
}
