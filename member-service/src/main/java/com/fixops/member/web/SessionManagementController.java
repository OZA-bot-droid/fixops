package com.fixops.member.web;

import com.fixops.member.security.RefreshCookieSupport;
import com.fixops.member.service.AuthService;
import com.fixops.member.service.RequestRateLimiter;
import com.fixops.member.service.SessionManagementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/members/sessions")
public class SessionManagementController {
    private final AuthService auth;
    private final SessionManagementService service;
    private final RequestRateLimiter limiter;

    public SessionManagementController(AuthService auth, SessionManagementService service,
                                       RequestRateLimiter limiter) {
        this.auth = auth;
        this.service = service;
        this.limiter = limiter;
    }

    public record Revoke(@NotNull UUID sessionId) {}

    @GetMapping
    public ResponseEntity<Map<String,Object>> list(JwtAuthenticationToken user) {
        long member = Long.parseLong(user.getName());
        limiter.check("session-list", Long.toString(member), 30, 60);
        return response(Map.of("sessions", auth.listActiveSessions(member, sid(user))));
    }

    @PostMapping("/revoke")
    public ResponseEntity<Map<String,Object>> revoke(@Valid @RequestBody Revoke req,
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String cookie,
            JwtAuthenticationToken user) {
        long member = Long.parseLong(user.getName());
        requireCookie(cookie);
        limiter.check("session-revoke", Long.toString(member), 10, 60);
        return response(Map.of("revokedCount", service.revokeOne(member, sid(user), cookie, req.sessionId())));
    }

    @PostMapping("/revoke-others")
    public ResponseEntity<Map<String,Object>> revokeOthers(
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String cookie,
            JwtAuthenticationToken user) {
        long member = Long.parseLong(user.getName());
        requireCookie(cookie);
        limiter.check("session-revoke", Long.toString(member), 10, 60);
        return response(Map.of("revokedCount", service.revokeOthers(member, sid(user), cookie)));
    }

    private UUID sid(JwtAuthenticationToken user) {
        return UUID.fromString(user.getToken().getClaimAsString("sid"));
    }

    private void requireCookie(String cookie) {
        if (cookie == null || cookie.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "REFRESH_COOKIE_MISSING");
    }

    private ResponseEntity<Map<String,Object>> response(Object data) {
        // Never clear or rotate the current browser's refresh cookie here.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));
    }
}
