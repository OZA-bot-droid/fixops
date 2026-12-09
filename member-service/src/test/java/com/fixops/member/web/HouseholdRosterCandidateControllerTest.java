package com.fixops.member.web;

import com.fixops.member.service.HouseholdRosterCandidateService;
import com.fixops.member.service.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HouseholdRosterCandidateControllerTest {
    private final HouseholdRosterCandidateService service=mock(HouseholdRosterCandidateService.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final HouseholdRosterCandidateController controller=new HouseholdRosterCandidateController(service,limiter);
    private JwtAuthenticationToken token(String type){return new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("1").claim("account_type",type).build());}
    @Test void responseIsNotCached(){var data=new HouseholdRosterCandidateService.Result("40","VACANT","0",null,"NONE",0,List.of());when(service.find(1,20,30,40)).thenReturn(data);var response=controller.find(20,30,40,token("PERSONAL"));assertEquals(200,response.getStatusCode().value());assertTrue(response.getHeaders().getCacheControl().contains("no-store"));assertEquals(data,response.getBody().get("data"));verify(limiter).check("household-roster-candidates","1",30,60);}
    @Test void householdCannotCallAdminEndpoint(){assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.find(20,30,40,token("HOUSEHOLD"))).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void invalidTargetCannotCallService(){assertEquals(400,assertThrows(ResponseStatusException.class,()->controller.find(20,30,0,token("PERSONAL"))).getStatusCode().value());verifyNoInteractions(service,limiter);}
}
