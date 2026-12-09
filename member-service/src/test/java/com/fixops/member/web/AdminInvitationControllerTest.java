package com.fixops.member.web;

import com.fixops.member.service.AdminInvitationMailer;
import com.fixops.member.service.MembershipService;
import com.fixops.member.service.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminInvitationControllerTest {
    private final MembershipService service=mock(MembershipService.class);
    private final AdminInvitationMailer mailer=mock(AdminInvitationMailer.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final MembershipController controller=new MembershipController(service,mailer,limiter);
    private JwtAuthenticationToken jwt(){return new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("1").claim("account_type","PERSONAL").build());}
    @Test void invitationResponseReportsSmtpSubmissionWithoutClaimingDelivery(){
        when(service.invite(20L,1L,"a@example.invalid","ADMIN",java.util.List.of())).thenReturn(Map.of("id",40L,"token","fixture","role","ADMIN","expiresIn",86400));
        when(mailer.send("a@example.invalid","fixture")).thenReturn(true);
        var response=controller.invite(20L,new MembershipController.Invite("a@example.invalid","ADMIN"),jwt());
        assertEquals(201,response.getStatusCode().value());
        assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(true,((Map<?,?>)response.getBody().get("data")).get("emailSubmitted"));
        verify(limiter).check("admin-invitation-issue","1",10,60);
    }
    @Test void acceptanceIsNotCached(){
        when(service.accept(1L,"fixture")).thenReturn(Map.of("role","ADMIN","status","PENDING_ACTIVATION"));
        var response=controller.accept(new MembershipController.Accept("fixture"),jwt());
        assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
        assertEquals("PENDING_ACTIVATION",((Map<?,?>)response.getBody().get("data")).get("status"));
        verifyNoInteractions(mailer);
    }
}
