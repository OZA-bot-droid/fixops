package com.fixops.member.web;

import com.fixops.member.service.HouseholdLifecycleService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/members/household")
public class HouseholdActivationController {
    private final HouseholdLifecycleService lifecycle;
    private final RequestRateLimiter limiter;
    public HouseholdActivationController(HouseholdLifecycleService lifecycle,RequestRateLimiter limiter){this.lifecycle=lifecycle;this.limiter=limiter;}
    public record Activation(@NotBlank @Size(max=100) String loginId,@NotBlank @Size(max=128) String activationCode,@NotBlank @Size(min=12,max=72) String password){}
    @PostMapping("/activate")
    public ResponseEntity<Map<String,Object>> activate(@Valid @RequestBody Activation req){
        String login=req.loginId().trim().toLowerCase(java.util.Locale.ROOT);
        limiter.check("household-activate-global","all",120,60);
        limiter.check("household-activate-id",login,5,300);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(lifecycle.activate(login,req.activationCode().trim(),req.password())));
    }
}
