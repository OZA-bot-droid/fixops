package com.fixops.member.web;

import com.fixops.member.service.HouseholdProfileReadService;
import com.fixops.member.service.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HouseholdProfileReadControllerTest {
    private final HouseholdProfileReadService service=mock(HouseholdProfileReadService.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final HouseholdProfileReadController controller=new HouseholdProfileReadController(service,limiter);
    private JwtAuthenticationToken token(String subject,String type,boolean occupancy){
        var b=Jwt.withTokenValue("fixture").header("alg","RS256").subject(subject).claim("account_type",type);
        if(occupancy)b.claim("occupancy_version",2L);
        return new JwtAuthenticationToken(b.build());
    }
    @Test void responseNoStoreAndRateLimit(){var data=new HouseholdProfileReadService.Result("40","2","ROSTER","***","***-****-1234");when(service.read(1,20,30,40,"2")).thenReturn(data);var response=controller.read(20,30,40,"2",token("1","PERSONAL",false));assertEquals(200,response.getStatusCode().value());assertTrue(response.getHeaders().getCacheControl().contains("no-store"));assertEquals(data,response.getBody().get("data"));verify(limiter).check("household-profile-read","1",30,60);}
    @Test void householdTokenDenied(){assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.read(20,30,40,"2",token("1","HOUSEHOLD",true))).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void personalTokenWithOccupancyDenied(){assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.read(20,30,40,"2",token("1","PERSONAL",true))).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void invalidSubjectDenied(){assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.read(20,30,40,"2",token("invalid","PERSONAL",false))).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void invalidTargetRejected(){assertEquals(400,assertThrows(ResponseStatusException.class,()->controller.read(20,30,0,"2",token("1","PERSONAL",false))).getStatusCode().value());verifyNoInteractions(service,limiter);}
    @Test void rateLimitDeniesBeforeService(){doThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED")).when(limiter).check("household-profile-read","1",30,60);assertEquals(429,assertThrows(ResponseStatusException.class,()->controller.read(20,30,40,"2",token("1","PERSONAL",false))).getStatusCode().value());verifyNoInteractions(service);}
}
