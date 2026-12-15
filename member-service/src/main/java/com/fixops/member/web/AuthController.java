package com.fixops.member.web;

import com.fixops.member.service.AuthService;
import com.fixops.member.service.LoginIdentifier;
import com.fixops.member.security.RefreshCookieSupport;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/members")
public class AuthController {
    private final AuthService auth;
    private final RefreshCookieSupport cookies;
    @org.springframework.beans.factory.annotation.Autowired
    private com.fixops.member.service.RequestRateLimiter limiter;

    public AuthController(AuthService auth, RefreshCookieSupport cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    public record Signup(@Email @NotBlank String email, @NotBlank @Size(min = 12, max = 100) String password,
                         @NotBlank @Size(max = 100) String name, @Size(max=30) String loginId) {
        public Signup(String email,String password,String name){this(email,password,name,null);}
    }
    public record Login(@Email @Size(max=255) String email, @Size(max=100) String loginId, @NotBlank @Size(max=100) String password) {
        public Login(String email,String password){this(email,null,password);}
    }
    // 최초 복원은 body 없음. 기존 세션 갱신은 예상 SID/memberId를 함께 보낸다.
    public record RefreshExpectation(UUID sessionId, Long memberId) {}

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> signup(@Valid @RequestBody Signup req) {
        limiter.check("signup-global", "all", 120, 60);
        limiter.check("signup-email", req.email().trim().toLowerCase(Locale.ROOT), 3, 3600);
        // Keep legacy email-only clients compatible; new UI requires an ID.
        var m = req.loginId()==null?auth.signup(req.email(), req.password(), req.name()):auth.signup(req.email(),req.password(),req.name(),req.loginId());
        return Api.ok(Map.of("id", m.id, "email", m.email, "emailVerified", m.emailVerified));
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@Valid @RequestBody Login req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        limiter.check("login-global", "all", 300, 60);
        var identifier=LoginIdentifier.parse(req.email(),req.loginId());
        limiter.check(identifier.household()?"login-household":"login-email", identifier.value(), 10, 60);
        return tokenResponse(identifier.household()?auth.loginHousehold(identifier.value(),req.password(),userAgent):auth.login(identifier.value(),req.password(),userAgent));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refresh(
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String refreshToken,
            @RequestBody(required = false) RefreshExpectation expected) {
        requireCookie(refreshToken);
        var tokens = auth.refresh(refreshToken, expected == null ? null : expected.sessionId(),
                expected == null ? null : expected.memberId());
        return tokenResponse(tokens);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String refreshToken,
            JwtAuthenticationToken user) {
        requireCookie(refreshToken);
        if(isHousehold(user))auth.logoutHousehold(Long.valueOf(user.getName()),sid(user),occupancy(user),refreshToken);
        else auth.logout(Long.valueOf(user.getName()), sid(user), refreshToken);
        return cleared(Map.of("loggedOut", true));
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Map<String, Object>> logoutAll(
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String refreshToken,
            JwtAuthenticationToken user) {
        requireCookie(refreshToken);
        auth.logoutAll(Long.valueOf(user.getName()), sid(user), refreshToken);
        return cleared(Map.of("loggedOutAll", true));
    }

    @GetMapping("/me")
    public Map<String, Object> me(JwtAuthenticationToken user) {
        return Api.ok(isHousehold(user)?auth.currentHousehold(Long.parseLong(user.getName()),sid(user),occupancy(user)):auth.currentMember(Long.parseLong(user.getName())));
    }

    public record LoginIdRegistration(@NotBlank @Size(max=30) String loginId,@NotBlank @Size(max=100) String currentPassword) {}
    @PostMapping("/me/login-id")
    public Map<String,Object> registerLoginId(@Valid @RequestBody LoginIdRegistration req,JwtAuthenticationToken user){
        if(isHousehold(user))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        long id=Long.parseLong(user.getName());
        limiter.check("personal-login-id-register",Long.toString(id),5,300);
        return Api.ok(auth.registerPersonalLoginId(id,req.loginId(),req.currentPassword()));
    }

    public record ProfileUpdate(@NotBlank @Size(max = 100) String name) {}
    public record PasswordChange(@NotBlank @Size(max = 100) String currentPassword,
                                 @NotBlank @Size(min = 12, max = 100) String newPassword) {}

    @PatchMapping("/me")
    public Map<String, Object> updateProfile(@Valid @RequestBody ProfileUpdate req, JwtAuthenticationToken user) {
        Long id = Long.valueOf(user.getName());
        limiter.check("profile-update", id.toString(), 10, 60);
        return Api.ok(auth.updateProfile(id, req.name()));
    }

    @PostMapping("/password/change")
    public ResponseEntity<Map<String, Object>> changePassword(
            @Valid @RequestBody PasswordChange req,
            @CookieValue(name = RefreshCookieSupport.COOKIE_NAME, required = false) String refreshToken,
            JwtAuthenticationToken user) {
        requireCookie(refreshToken);
        Long id = Long.valueOf(user.getName());
        limiter.check("password-change", id.toString(), 5, 300);
        auth.changePassword(id, sid(user), refreshToken, req.currentPassword(), req.newPassword());
        return cleared(Map.of("passwordChanged", true));
    }

    @PostMapping("/clear-cookie")
    public ResponseEntity<Map<String, Object>> clearCookie() {
        // 명시적인 브라우저 쿠키 초기화 API. 서버 세션 종료는 보장하지 않는다.
        // 일반 프론트 재로그인 경로에서는 다른 탭의 쿠키 보호를 위해 호출하지 않는다.
        return cleared(Map.of("cookieCleared", true));
    }

    private boolean isHousehold(JwtAuthenticationToken user){
        return "HOUSEHOLD".equals(user.getToken().getClaims().get("account_type"));
    }
    private long occupancy(JwtAuthenticationToken user){
        Object raw=user.getToken().getClaims().get("occupancy_version");
        if(!(raw instanceof Integer||raw instanceof Long)||((Number)raw).longValue()<=0)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
        return ((Number)raw).longValue();
    }

    private UUID sid(JwtAuthenticationToken user) {
        return UUID.fromString(user.getToken().getClaimAsString("sid"));
    }

    private void requireCookie(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "REFRESH_COOKIE_MISSING");
    }

    private ResponseEntity<Map<String, Object>> tokenResponse(AuthService.TokenResult tokens) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.create(tokens.refreshToken(), tokens.refreshExpiresAt()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Api.ok(tokens.publicBody()));
    }

    private ResponseEntity<Map<String, Object>> cleared(Map<String, Object> data) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Api.ok(data));
    }
}
