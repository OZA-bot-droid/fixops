package com.fixops.member.web;
import com.fixops.member.service.MemberPhoneService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MemberPhoneControllerTest {
    private final MemberPhoneService service=mock(MemberPhoneService.class);
    private final MemberPhoneController controller=new MemberPhoneController(service);
    private final UUID sid=UUID.randomUUID(), challenge=UUID.randomUUID();
    private final JwtAuthenticationToken user=new JwtAuthenticationToken(Jwt.withTokenValue("test-token").header("alg","RS256").subject("7").claim("sid",sid.toString()).build());
    @Test void statusUsesAuthenticatedMember(){when(service.status(7L)).thenReturn(Map.of("registered",false));var res=controller.status(user);verify(service).status(7L);assertEquals("no-store",res.getHeaders().getCacheControl());assertNull(res.getHeaders().getFirst(HttpHeaders.SET_COOKIE));}
    @Test void requestUsesAuthenticatedMemberAndSession(){when(service.request(7L,sid,"01012345678","password")).thenReturn(Map.of("challengeId",challenge));var res=controller.request(new MemberPhoneController.Request("01012345678","password"),user);verify(service).request(7L,sid,"01012345678","password");assertEquals("no-store",res.getHeaders().getCacheControl());assertNull(res.getHeaders().getFirst(HttpHeaders.SET_COOKIE));}
    @Test void failedVerificationBecomesBadRequest(){when(service.verify(7L,sid,"01012345678","password",challenge,"012345")).thenReturn(Map.of("verified",false));assertEquals(400,assertThrows(ResponseStatusException.class,()->controller.verify(new MemberPhoneController.Verify("01012345678","password",challenge,"012345"),user)).getStatusCode().value());}
}
