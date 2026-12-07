package com.fixops.member.web;
import com.fixops.member.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SessionManagementControllerTest {
    final AuthService auth=mock(AuthService.class);
    final SessionManagementService service=mock(SessionManagementService.class);
    final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    final SessionManagementController controller=new SessionManagementController(auth,service,limiter);
    final UUID sid=UUID.randomUUID(), target=UUID.randomUUID();
    final JwtAuthenticationToken user=new JwtAuthenticationToken(Jwt.withTokenValue("test-token").header("alg","RS256").subject("7").claim("sid",sid.toString()).build());
    void headers(org.springframework.http.ResponseEntity<?> response){assertNull(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE));assertEquals("no-store",response.getHeaders().getCacheControl());}
    @Test void listUsesJwtAndNoCache(){when(auth.listActiveSessions(7L,sid)).thenReturn(List.of());var response=controller.list(user);headers(response);verify(limiter).check("session-list","7",30,60);verify(auth).listActiveSessions(7L,sid);}
    @Test void revokeUsesJwtCookieAndTarget(){when(service.revokeOne(7L,sid,"cookie",target)).thenReturn(1);var response=controller.revoke(new SessionManagementController.Revoke(target),"cookie",user);headers(response);assertEquals(Map.of("revokedCount",1),response.getBody().get("data"));verify(limiter).check("session-revoke","7",10,60);verify(service).revokeOne(7L,sid,"cookie",target);}
    @Test void revokeOthersKeepsCookie(){when(service.revokeOthers(7L,sid,"cookie")).thenReturn(2);var response=controller.revokeOthers("cookie",user);headers(response);assertEquals(Map.of("revokedCount",2),response.getBody().get("data"));verify(limiter).check("session-revoke","7",10,60);}
    @Test void missingCookieStopsRequest(){assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.revokeOthers(null,user)).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void rateLimitStopsMutation(){doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED")).when(limiter).check("session-revoke","7",10,60);assertEquals(429,assertThrows(ResponseStatusException.class,()->controller.revoke(new SessionManagementController.Revoke(target),"cookie",user)).getStatusCode().value());verifyNoInteractions(service);}
}
