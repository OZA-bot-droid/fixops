package com.fixops.member.web;
import com.fixops.member.security.RefreshCookieSupport;
import com.fixops.member.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PasswordChangeControllerTest {
    final AuthService auth = mock(AuthService.class);
    final RequestRateLimiter limiter = mock(RequestRateLimiter.class);
    final UUID sid = UUID.randomUUID();
    final AuthController controller = new AuthController(auth,new RefreshCookieSupport());
    final JwtAuthenticationToken user = new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("10").claim("sid",sid.toString()).build());
    final AuthController.PasswordChange body = new AuthController.PasswordChange("old-password-123","new-password-456");
    PasswordChangeControllerTest(){ReflectionTestUtils.setField(controller,"limiter",limiter);}
    @Test void successClearsCookie() {
        var res = controller.changePassword(body,"test-cookie",user);
        assertEquals(HttpStatus.OK,res.getStatusCode());
        String cookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie); assertTrue(cookie.startsWith("fixops_refresh="));
        assertTrue(cookie.contains("Max-Age=0")); assertTrue(cookie.contains("Path=/api/members")); assertTrue(cookie.contains("HttpOnly"));
        verify(limiter).check("password-change","10",5,300);
        verify(auth).changePassword(10L,sid,"test-cookie",body.currentPassword(),body.newPassword());
    }
    @Test void rateLimitStopsService() {
        doThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED")).when(limiter).check("password-change","10",5,300);
        var error = assertThrows(ResponseStatusException.class,()->controller.changePassword(body,"test-cookie",user));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS,error.getStatusCode()); verifyNoInteractions(auth);
    }
    @Test void missingCookieStopsService() {
        assertThrows(ResponseStatusException.class,()->controller.changePassword(body,null,user)); verifyNoInteractions(auth,limiter);
    }
}
