package com.fixops.member.web;

import com.fixops.member.service.HouseholdPasswordResetService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class HouseholdPasswordResetController {
    private final HouseholdPasswordResetService service;
    private final RequestRateLimiter limiter;
    public HouseholdPasswordResetController(HouseholdPasswordResetService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    public record Issue(@NotBlank @Size(max=19) String expectedOccupancyVersion,@NotBlank @Size(max=200) String reason){}
    public record Confirm(@NotBlank @Size(max=100) String loginId,@NotBlank @Size(min=43,max=43) String resetCode,@NotBlank @Size(min=12,max=100) String newPassword){}
    @PostMapping("/organizations/{org}/complexes/{complex}/household-accounts/{member}/password-reset")
    public ResponseEntity<Map<String,Object>> issue(@PathVariable long org,@PathVariable long complex,@PathVariable long member,@Valid @RequestBody Issue req,JwtAuthenticationToken token){
        if(!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL")))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        long actor=Long.parseLong(token.getName());
        limiter.check("household-password-issue-actor",Long.toString(actor),20,60);
        limiter.check("household-password-issue-target",Long.toString(member),5,300);
        return ok(service.issue(actor,org,complex,member,req.expectedOccupancyVersion(),req.reason()));
    }
    @PostMapping("/members/household/password/reset")
    public ResponseEntity<Map<String,Object>> confirm(@Valid @RequestBody Confirm req){
        limiter.check("household-password-confirm-global","all",120,60);
        limiter.check("household-password-confirm-id",req.loginId().strip().toLowerCase(java.util.Locale.ROOT),10,300);
        if(!service.confirm(req.loginId(),req.resetCode(),req.newPassword()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return ok(Map.of("passwordChanged",true));
    }
    private ResponseEntity<Map<String,Object>> ok(Object data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));}
}
