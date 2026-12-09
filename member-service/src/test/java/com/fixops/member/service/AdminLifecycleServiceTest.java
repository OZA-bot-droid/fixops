package com.fixops.member.service;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;
class AdminLifecycleServiceTest {
 @Test void selfTransferRejectedBeforeDatabaseAccess(){
  var db=mock(JdbcTemplate.class);var auth=mock(AuthService.class);
  var service=new AdminLifecycleService(db,auth);
  assertThrows(ResponseStatusException.class,()->service.transfer(1,2,2,null));
  verifyNoInteractions(db,auth);
 }
 @Test void staleOrMissingStateRejected(){
  var actual=new AdminLifecycleService.State(List.of(4L),List.of(new AdminLifecycleService.Grant("4","AI_CHAT")));
  assertDoesNotThrow(()->AdminLifecycleService.requireExpected(actual,actual));
  assertThrows(ResponseStatusException.class,()->AdminLifecycleService.requireExpected(null,actual));
  assertThrows(ResponseStatusException.class,()->AdminLifecycleService.requireExpected(new AdminLifecycleService.State(List.of(5L),List.of()),actual));
 }
 @Test void invalidRevokeAndReplaceDoNotTouchDatabase(){
  var db=mock(JdbcTemplate.class);var auth=mock(AuthService.class);var service=new AdminLifecycleService(db,auth);
  assertThrows(ResponseStatusException.class,()->service.revoke(1,2,2,null));
  assertThrows(ResponseStatusException.class,()->service.replace(0,2,3,null,List.of(),List.of()));
  verifyNoInteractions(db,auth);
 }
}
