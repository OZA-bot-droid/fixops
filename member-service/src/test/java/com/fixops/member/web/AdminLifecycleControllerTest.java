package com.fixops.member.web;
import com.fixops.member.service.AdminLifecycleService;
import com.fixops.member.service.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AdminLifecycleControllerTest {
 @Test void allMutationsRemainBlocked(){
  var service=mock(AdminLifecycleService.class);var limiter=mock(RequestRateLimiter.class);
  var c=new AdminLifecycleController(service,limiter);
  var jwt=Jwt.withTokenValue("fixture").header("alg","RS256").subject("2").claim("account_type","PERSONAL").build();
  var token=new JwtAuthenticationToken(jwt);
  var expected=new AdminLifecycleService.State(List.of(),List.of());
  when(service.status(1,2)).thenReturn(Map.of("enabled",false));
  assertEquals(409,assertThrows(ResponseStatusException.class,()->c.transfer(1,3,expected,token)).getStatusCode().value());
  assertEquals(409,assertThrows(ResponseStatusException.class,()->c.revoke(1,3,expected,token)).getStatusCode().value());
  assertEquals(409,assertThrows(ResponseStatusException.class,()->c.replace(1,3,new AdminLifecycleController.Change(expected,List.of(),List.of()),token)).getStatusCode().value());
  verify(service,times(3)).status(1,2);
  verifyNoMoreInteractions(service);
 }
 @Test void unauthenticatedCannotQueryStatus(){
  var service=mock(AdminLifecycleService.class);
  var c=new AdminLifecycleController(service,mock(RequestRateLimiter.class));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->c.status(1,null)).getStatusCode().value());
  verifyNoInteractions(service);
 }
}
