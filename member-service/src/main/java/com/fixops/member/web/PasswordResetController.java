package com.fixops.member.web;

import com.fixops.member.service.PasswordResetService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import java.util.Map;

@RestController
@RequestMapping("/members/password/reset")
public class PasswordResetController {
    private final PasswordResetService reset;
    private final RequestRateLimiter limiter;
    public PasswordResetController(PasswordResetService reset, RequestRateLimiter limiter) {
        this.reset = reset; this.limiter = limiter;
    }
    public record Request(@NotBlank @Email @Size(max=254) String email) {}
    public record Verify(@NotBlank @Email @Size(max=254) String email,
                         @NotBlank @Pattern(regexp="[0-9]{6}") String code) {}
    public record Confirm(@NotBlank @Email @Size(max=254) String email,
                          @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
                          @NotBlank @Size(min=12,max=100) String newPassword) {}
    @PostMapping("/request")
    public ResponseEntity<Map<String,Object>> request(@Valid @RequestBody Request req) {
        String email = PasswordResetService.normalize(req.email());
        limiter.check("password-reset-request-global", "all", 60, 60);
        limiter.check("password-reset-request-email", email, 1, 60);
        limiter.check("password-reset-request-hour", email, 5, 3600);
        reset.request(email);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(Map.of("accepted",true)));
    }
    @PostMapping("/verify")
    public ResponseEntity<Map<String,Object>> verify(@Valid @RequestBody Verify req) {
        String email = PasswordResetService.normalize(req.email());
        limiter.check("password-reset-verify-global", "all", 120, 60);
        limiter.check("password-reset-verify-email", email, 5, 300);
        limiter.check("password-reset-verify-hour", email, 15, 3600);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(Map.of("token", reset.verify(email, req.code()))));
    }
    @PostMapping("/confirm")
    public ResponseEntity<Map<String,Object>> confirm(@Valid @RequestBody Confirm req) {
        String email = PasswordResetService.normalize(req.email());
        limiter.check("password-reset-confirm-global", "all", 120, 60);
        limiter.check("password-reset-confirm-email", email, 5, 300);
        reset.confirm(email, req.token(), req.newPassword());
        // Anonymous endpoint: never clear another account's shared browser cookie.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(Map.of("passwordReset",true)));
    }
}
